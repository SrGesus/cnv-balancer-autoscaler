package pt.ulisboa.tecnico.cnv.loadbalancer.model;

import ml.dmlc.xgboost4j.java.Booster;
import ml.dmlc.xgboost4j.java.DMatrix;
import ml.dmlc.xgboost4j.java.XGBoost;
import pt.ulisboa.tecnico.cnv.loadbalancer.WorkloadPipeline;
import pt.ulisboa.tecnico.cnv.metrics.MetricsStorageSystem;
import pt.ulisboa.tecnico.cnv.metrics.Params;
import pt.ulisboa.tecnico.cnv.metrics.ParamsFactory;
import pt.ulisboa.tecnico.cnv.metrics.StoredMetric;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class RetrainingTask<T extends Params> implements Runnable {

    private final WorkloadPipeline targetPipeline;
    private final ParamsFactory<T> paramsFactory;

    private final List<StoredMetric<T>> slidingWindow = new ArrayList<>();
    private static final int MAX_WINDOW_SIZE = 1024;
    private static final int TRAIN_SIZE = 256;

    public RetrainingTask(WorkloadPipeline targetPipeline, ParamsFactory<T> paramsFactory) {
        this.targetPipeline = targetPipeline;
        this.paramsFactory = paramsFactory;
    }

    @Override
    public void run() {
        String workloadId = paramsFactory.workload();
        System.out.println("Retraining Model for: " + workloadId);

        try {
            List<StoredMetric<T>> newMetrics = MetricsStorageSystem.queryRange(paramsFactory);

            if (newMetrics.isEmpty()) {
                System.out.println("No new data for " + workloadId + ". Skipping retrain.");
                return;
            }

            slidingWindow.addAll(newMetrics);
            if (slidingWindow.size() > MAX_WINDOW_SIZE) {
                int excess = slidingWindow.size() - MAX_WINDOW_SIZE;
                slidingWindow.subList(0, excess).clear();
            }

            if (slidingWindow.size() < TRAIN_SIZE) {
                System.out.println("Not enough samples...");
                return;
            }

            int rowCount = slidingWindow.size();
            int featureCount = slidingWindow.get(0).params.toFeatureVector().length;

            float[] featureData = new float[rowCount * featureCount];
            float[] labels = new float[rowCount];

            for (int i = 0; i < rowCount; i++) {
                StoredMetric<T> metric = slidingWindow.get(i);

                float[] features = metric.params.toFeatureVector();
                System.arraycopy(features, 0, featureData, i * featureCount, featureCount);

                // Compute true complexity based on javassist metrics
                long trueComplexity = paramsFactory.complexityHeuristic(metric.metrics);
                labels[i] = (float) Math.log1p(trueComplexity);

                // Also update similarity cache
                targetPipeline.updateCache(metric.params, trueComplexity);
            }

            DMatrix trainMatrix = new DMatrix(featureData, rowCount, featureCount, Float.NaN);
            trainMatrix.setLabel(labels);

            Map<String, Object> hyperParams = new HashMap<>();
            hyperParams.put("objective", "reg:squarederror");
            hyperParams.put("max_depth", 5);
            hyperParams.put("eta", 0.1f);
            hyperParams.put("tree_method", "hist");
            hyperParams.put("nthread", 1);

            Map<String, DMatrix> watches = new HashMap<>();
            watches.put("train", trainMatrix);

            Booster newModel = XGBoost.train(trainMatrix, hyperParams, 75, watches, null, null);

            // 6. Save and Hot-Swap in the Load Balancer
            String newModelPath = "/tmp/" + workloadId + "_latest.bin";
            newModel.saveModel(newModelPath);
            trainMatrix.dispose();

            targetPipeline.hotSwapModel(newModelPath);
        } catch (Exception e) {
            System.err.println("Retraining failed for " + workloadId + ": " + e.getMessage());
        }
    }
}