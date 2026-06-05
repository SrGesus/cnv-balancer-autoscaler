package pt.ulisboa.tecnico.cnv.loadbalancer;

import java.net.InetSocketAddress;
import java.util.Map;

import com.sun.net.httpserver.HttpServer;

import pt.ulisboa.tecnico.cnv.loadbalancer.model.RetrainingManager;
import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager;
import pt.ulisboa.tecnico.cnv.metrics.MetricsStorageSystem;

public class Main {
    public static void main(String[] args) throws Exception {
        MetricsStorageSystem.createTableIfNotExists();

        Map<String, WorkloadPipeline> pipelines = Map.of(
                "fractals", new WorkloadPipeline("fractals", "./models/fractals_baseline.bin"),
                "grayscott", new WorkloadPipeline("grayscott", "./models/grayscott_baseline.bin"),
                "dna", new WorkloadPipeline("dna", "./models/dna_baseline.bin"));

        RetrainingManager retrainMgr = new RetrainingManager();
        retrainMgr.startScheduling(pipelines);

        WorkerManager workerManager = new WorkerManager(200_000_000L);
        HealthChecker healthChecker = new HealthChecker(workerManager);

        LoadBalancer loadBalancer = new LoadBalancer(pipelines, workerManager);
        AutoScaler autoScaler = new AutoScaler(workerManager);

        autoScaler.setupBatchTimer();

        HttpServer server = HttpServer.create(new InetSocketAddress(80), 0);
        server.createContext("/", loadBalancer);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        healthChecker.startHealthChecks();
    }

}
