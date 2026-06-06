package pt.ulisboa.tecnico.cnv.loadbalancer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.stream.Collectors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.DnaParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.FractalsParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.GrayscottParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager;
import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager.Worker;
import pt.ulisboa.tecnico.cnv.metrics.MetricsStorageSystem;
import pt.ulisboa.tecnico.cnv.metrics.Params;
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.lambda.model.InvokeRequest;
import software.amazon.awssdk.services.lambda.model.InvokeResponse;

public class LoadBalancer implements HttpHandler {

    private final Map<String, WorkloadPipeline> pipelines;
    private final WorkerManager workerManager;
    private final long COMPLEXITY_COST_FALLBACK = 100_000_000L;
    private final int MAX_RETRIES = 3;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public LoadBalancer(Map<String, WorkloadPipeline> pipelines, WorkerManager workerManager) {
        this.pipelines = pipelines;
        this.workerManager = workerManager;
    }

    private Params extractParams(String path, Map<String, String> queryMap)
            throws IllegalArgumentException, NumberFormatException {
        if (path.contains("fractals"))
            return FractalsParams.getFactory().fromReq(queryMap);
        if (path.contains("grayscott"))
            return GrayscottParams.getFactory().fromReq(queryMap);
        if (path.contains("dna"))
            return DnaParams.getFactory().fromReq(queryMap);
        throw new IllegalArgumentException("Unknown workload: " + path);
    }

    private void sendErrorResponse(HttpExchange he, int code, String msg) throws IOException {
        byte[] msgBytes = msg.getBytes();
        he.sendResponseHeaders(code, msgBytes.length);
        try (OutputStream os = he.getResponseBody()) {
            os.write(msgBytes);
        }
    }

    @Override
    public void handle(HttpExchange he) throws IOException {
        // Handling CORS
        he.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        if (he.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
            he.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, OPTIONS");
            he.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type,Authorization");
            he.sendResponseHeaders(204, -1);
            return;
        }

        if (!he.getRequestMethod().equalsIgnoreCase("GET")) {
            sendErrorResponse(he, 405, "Method Not Allowed - Use GET");
            return;
        }

        String path = he.getRequestURI().getPath().replace("/", "");
        String query = he.getRequestURI().getRawQuery();
        Map<String, String> queryMap = queryToMap(query);

        try {
            Params params = extractParams(path, queryMap);

            long estimatedCost = COMPLEXITY_COST_FALLBACK;
            if (pipelines.containsKey(path)) {
                long complexity = pipelines.get(path).estimateComplexity(params);
                if (complexity > 0)
                    estimatedCost = complexity;

                System.out.println(String.format("[%s]: Received request with complexity %d",
                        LoadBalancer.class.getSimpleName(), estimatedCost));
            }

            // Get least busy worker using workloadTracker
            // Dispatch to worker or lambda depending on current conditions
            // Use a retry loop?
            boolean requestSuccessful = false;
            int retries = 0;

            while (!requestSuccessful && retries < MAX_RETRIES) {
                System.out.println(String.format("[%s]: %d Workers are ready", LoadBalancer.class.getSimpleName(),
                        workerManager.getReadyWorkers().size()));
                Worker w = workerManager.getLeastBusyWorker();

                boolean doesWorkerHaveCapacity = false;

                if (w != null) {
                    synchronized (w) {
                        if (w.getComplexity() == 0
                                || w.getComplexity() + estimatedCost < workerManager.getMaxWorkerComplexity()) {
                            doesWorkerHaveCapacity = true;
                            System.out.println(
                                    String.format("[%s]: Worker with %d complexity capacity will take this request",
                                            LoadBalancer.class.getSimpleName(),
                                            workerManager.getMaxWorkerComplexity() - w.getComplexity()));
                            w.addComplexity(estimatedCost);
                        }
                    }
                }

                if (doesWorkerHaveCapacity) {
                    try {
                        requestToWorker(w, he, params);
                        requestSuccessful = true;
                    } catch (Exception e) {
                        System.err.println(
                                "Error ocurred while requesting ec2 worker " + w.getHost() + ": " + e.getMessage());
                        e.printStackTrace();
                        retries++;
                        System.err.println(String.format("Retry number %d...", retries));
                        Thread.sleep(1000 << retries);
                    } finally {
                        w.addComplexity(-estimatedCost);
                    }
                } else {
                    System.out
                            .println(String.format("[%s]: No worker with enough complexity capacity. Routing to lambda",
                                    LoadBalancer.class.getSimpleName()));
                    workerManager.addLambdaRoutedComplexity(estimatedCost);
                    try {
                        requestToLambda(w, he, params);
                        requestSuccessful = true;
                    } catch (Exception e) {
                        System.err.println(
                                "Error ocurred while requesting lambda worker " + w.getHost() + ": " + e.getMessage());
                        e.printStackTrace();
                        retries++;
                        System.err.println(String.format("Retry number %d...", retries));
                        Thread.sleep(1000 << retries);
                    } finally {
                        workerManager.addLambdaRoutedComplexity(-estimatedCost);
                    }
                }
            }

            if (!requestSuccessful) {
                sendErrorResponse(he, 502, "Failed to route request!");
            }
        } catch (NumberFormatException e) {
            String errorResponse = "{ \"error\":\"Invalid parameter format.\"}";
            sendErrorResponse(he, 400, errorResponse);
        } catch (IllegalArgumentException e) {
            String errorResponse = "{ \"error\":\"" + e.getMessage() + "\"}";
            sendErrorResponse(he, 400, errorResponse);
        } catch (Exception e) {
            e.printStackTrace();
            sendErrorResponse(he, 500, "Internal LB Error");
        }

    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(path))
                .GET()
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private void requestToWorker(Worker w, HttpExchange he, Params params) throws Exception {
        String targetWorker = w.getInstance().publicIpAddress();
        String path = he.getRequestURI().getPath();
        String query = he.getRequestURI().getRawQuery();
        String targetUri = "http://" + targetWorker + ":8000" + path + (query != null ? "?" + query : "");

        System.out.println("Forwarding" + path + "request to: " + targetWorker);
        HttpResponse<String> response = get(targetUri);

        // Return the worker's response to the client
        he.sendResponseHeaders(response.statusCode(),
                response.body().getBytes().length);
        OutputStream os = he.getResponseBody();
        os.write(response.body().getBytes());
        os.close();
    }

    private void requestToLambda(Worker w, HttpExchange he, Params params) throws Exception {
        LambdaClient awsLambda = LambdaClient.builder()
                .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
                .region(MetricsStorageSystem.REGION)
                .build();

        SdkBytes payload = SdkBytes.fromUtf8String(params.toJson());

        InvokeRequest request = InvokeRequest.builder().functionName("lambda-" + params.workload()).payload(payload)
                .build();

        InvokeResponse res = awsLambda.invoke(request);
        String value = res.payload().asUtf8String();

        // Return the worker's response to the client
        he.sendResponseHeaders(200,
                value.getBytes().length);
        OutputStream os = he.getResponseBody();
        os.write(value.getBytes());
        os.close();
        awsLambda.close();
    }

    private Map<String, String> queryToMap(String query) {
        if (query == null || query.isBlank()) {
            return Collections.emptyMap();
        }

        return Arrays.stream(query.split("&"))
                .map(pair -> pair.split("=", 2)) // Limit to 2 parts to avoid breaking values containing '='
                .collect(Collectors.toMap(
                        parts -> URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        parts -> parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "",
                        (existing, replacement) -> replacement // In case of duplicate keys, keep the latest one
                ));
    }
}