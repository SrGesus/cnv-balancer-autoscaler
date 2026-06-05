package pt.ulisboa.tecnico.cnv.loadbalancer.model;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import pt.ulisboa.tecnico.cnv.loadbalancer.WorkloadPipeline;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.DnaParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.FractalsParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.GrayscottParams;
import pt.ulisboa.tecnico.cnv.metrics.ParamsFactory;

public class RetrainingManager {

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(3);

    public void startScheduling(Map<String, WorkloadPipeline> activePipelines) {

        System.out.println("Initializing ML Retraining Manager...");

        ParamsFactory<DnaParams> dnaFactory = DnaParams.getFactory();
        RetrainingTask<DnaParams> dnaTask = new RetrainingTask<>(activePipelines.get(dnaFactory.workload()),
                dnaFactory);

        ParamsFactory<GrayscottParams> grayScottFactory = GrayscottParams.getFactory();
        RetrainingTask<GrayscottParams> grayscottTask = new RetrainingTask<>(
                activePipelines.get(grayScottFactory.workload()), grayScottFactory);

        ParamsFactory<FractalsParams> fractalsFactory = FractalsParams.getFactory();
        RetrainingTask<FractalsParams> fractalsTask = new RetrainingTask<>(
                activePipelines.get(fractalsFactory.workload()), fractalsFactory);

        scheduler.scheduleAtFixedRate(dnaTask, 2, 5, TimeUnit.MINUTES);
        scheduler.scheduleAtFixedRate(grayscottTask, 2, 5, TimeUnit.MINUTES);
        scheduler.scheduleAtFixedRate(fractalsTask, 2, 5, TimeUnit.MINUTES);
    }

    public void shutdown() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(60, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
        }
    }
}