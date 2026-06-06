package pt.ulisboa.tecnico.cnv.loadbalancer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager;
import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager.Worker;

public class HealthChecker {
    private static final int HEALTH_TIMEOUT_SEC = 5;

    private final WorkerManager workerManager;
    private final ScheduledExecutorService scheduler;
    private final HttpClient healthClient;

    public HealthChecker(WorkerManager manager) {
        this.workerManager = manager;
        this.scheduler = Executors.newSingleThreadScheduledExecutor();
        this.healthClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(HEALTH_TIMEOUT_SEC)).build();
    }

    public void startHealthChecks() {
        scheduler.scheduleAtFixedRate(() -> {
            // Iterate over all active workers
            for (Worker worker : workerManager.getHealthyWorkers()) {
                try {
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create("http://" + worker.getHost() + "/health"))
                            .GET()
                            .build();

                    HttpResponse<String> response = healthClient.send(request, HttpResponse.BodyHandlers.ofString());

                    if (response.statusCode() != 200) {
                        worker.setUnhealthy();
                        System.err.println("Worker " + worker.getHost() + "has become unhealthy");
                    } else {
                        if (worker.isUnhealthy()) {
                            worker.setActive();
                        }
                    }
                } catch (Exception e) {
                    worker.setUnhealthy();
                    System.err.println("Worker " + worker.getHost() + "has become unresponsive");
                }
            }
        }, 10, 10, TimeUnit.SECONDS); // Run every 10 seconds
    }
}