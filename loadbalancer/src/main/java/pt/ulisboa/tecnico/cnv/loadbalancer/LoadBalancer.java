package pt.ulisboa.tecnico.cnv.loadbalancer;

import java.io.IOException;
import java.io.OutputStream;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.DnaParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.FractalsParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.GrayscottParams;
import pt.ulisboa.tecnico.cnv.metrics.MetricsStorageSystem;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.lambda.model.InvokeRequest;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.lambda.model.InvokeResponse;
import software.amazon.awssdk.services.lambda.model.LambdaException;


public class LoadBalancer {
    public static void main(String[] args) throws Exception {
        MetricsStorageSystem.createTableIfNotExists();
        MetricsStorageSystem.queryRange(FractalsParams.getFactory());
        HttpServer server = HttpServer.create(new InetSocketAddress(8000), 0);
        server.createContext("/", new LoadBalancerHandler());
        // server.setExecutor(null); // creates a default executor
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
    }

    static class LoadBalancerHandler implements HttpHandler {

        private final float ALPHA = 0.5f; // Smoothing factor for complexity updates
        private final float LIMIT = 100.0f; // Maximum allowed complexity per worker

        private List<String> workers = Arrays.asList("worker1", "worker2", "worker3"); //placeholder urls
        private Map<String, Float> workerUsage = new HashMap<>();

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

            String targetWorker = getLeastBusyWorker();
            if (workerUsage.get(targetWorker) + ALPHA * getRequestComplexity(he) < LIMIT) {
                deployWorker(he, targetWorker);
            } else {
                invokeLambda(he);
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

        private String getLeastBusyWorker() {
            String leastBusyWorker = null;
            float minComplexity = Float.MAX_VALUE;

            for (String worker : workers) {
                float complexity = workerUsage.getOrDefault(worker, 0.0f);
                if (complexity < minComplexity) {
                    minComplexity = complexity;
                    leastBusyWorker = worker;
                }
            }
            return leastBusyWorker;
        }

        private float getRequestComplexity(HttpExchange he) {
            // Placeholder for actual complexity calculation logic
            // For demonstration, we can use a fixed value or derive it from the request
            return 10.0f; // Example fixed complexity
        }

        private void deployWorker(HttpExchange he, String targetWorker) {
            try {
                // Reconstruct the URI for the target worker
                String path = he.getRequestURI().getPath();
                String query = he.getRequestURI().getRawQuery();
                String targetUri = targetWorker + path + (query != null ? "?" + query : "");

                System.out.println("Forwarding request to: " + targetUri);
                HttpResponse<String> response = get(targetUri);

                // Return the worker's response to the client
                he.sendResponseHeaders(response.statusCode(), response.body().getBytes().length);
                OutputStream os = he.getResponseBody();
                os.write(response.body().getBytes());
                os.close();

            } catch (Exception e) {
                System.err.println("Error routing request: " + e.getMessage());
                String errorMsg = "502 Bad Gateway - Worker unavailable";
                try {
                    he.sendResponseHeaders(502, errorMsg.length());
                    OutputStream os = he.getResponseBody();
                    os.write(errorMsg.getBytes());
                    os.close();
                } catch (IOException ioException) {
                    // The client likely disconnected before we could send the 502. 
                    // Nothing left to do but log it.
                    System.err.println("Failed to send 502 response: " + ioException.getMessage());
                }
            }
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

        private void invokeLambda(HttpExchange he) {
            String path = he.getRequestURI().getPath();
            String query = he.getRequestURI().getRawQuery();

            String functionName = "lambda" + path.replace("/", "-");
            LambdaClient awsLambda = LambdaClient.builder().credentialsProvider(EnvironmentVariableCredentialsProvider.create()).build();
            try {
                String json;
                if (path.contains("fractals")) {
                    json = FractalsParams.getFactory().fromReq(queryToMap(query)).toJson();
                } else if (path.contains("grayscott")) {
                    json = GrayscottParams.getFactory().fromReq(queryToMap(query)).toJson();
                } else if (path.contains("dna")) {
                    json = DnaParams.getFactory().fromReq(queryToMap(query)).toJson();
                } else {
                    json = "{}"; // Default empty JSON for unknown paths
                }

                SdkBytes payload = SdkBytes.fromUtf8String(json) ;

                InvokeRequest request = InvokeRequest.builder().functionName(functionName).payload(payload).build();

                InvokeResponse res = awsLambda.invoke(request);
                String value = res.payload().asUtf8String() ;
                System.out.println(value);
                awsLambda.close();

            } catch (Exception e) {
                System.err.println("Error invoking Lambda: " + e.getMessage());
                String errorMsg = "502 Bad Gateway - Lambda invocation failed";
                try {
                    he.sendResponseHeaders(502, errorMsg.length());
                    OutputStream os = he.getResponseBody();
                    os.write(errorMsg.getBytes());
                    os.close();
                } catch (IOException ioException) {
                    System.err.println("Failed to send 502 response: " + ioException.getMessage());
                }
            }
        }

        private void updateWorkerUsage() {
            // TODO: Fetch metrics from dynamoDB and update complexity scores for workers.
            return;
        }
    }

}