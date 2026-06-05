package pt.ulisboa.tecnico.cnv.loadbalancer;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import ml.dmlc.xgboost4j.java.Booster;
import ml.dmlc.xgboost4j.java.DMatrix;
import ml.dmlc.xgboost4j.java.XGBoost;
import ml.dmlc.xgboost4j.java.XGBoostError;
import pt.ulisboa.tecnico.cnv.metrics.Params;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class WorkloadPipeline {

    private final String workloadId;
    private final Cache<String, Long> similarityCache;
    // NOTE: AtomicReference guarantees safety when the retraining thread hotSwaps
    // the model
    private final AtomicReference<Booster> activeModel;

    public WorkloadPipeline(String workloadId, String initialModelPath)
            throws XGBoostError {
        this.workloadId = workloadId;

        this.similarityCache = Caffeine.newBuilder()
                .maximumSize(128)
                .expireAfterWrite(15, TimeUnit.MINUTES)
                .build();

        // Load the initial pre-trained model
        Booster initialModel = XGBoost.loadModel(initialModelPath);
        this.activeModel = new AtomicReference<>(initialModel);
    }

    public long estimateComplexity(Params params) {
        String cacheKey = params.toFuzzyCacheKey();

        // Immediately get an accurate complexity cost based on recent and similar
        // requests
        Long exactRecentCost = similarityCache.getIfPresent(cacheKey);
        if (exactRecentCost != null) {
            return exactRecentCost;
        }

        // Cache does not contain a similar request, we must pass it to the inference
        // engine
        float[] featureVector = params.toFeatureVector();
        DMatrix dMatrix = null;

        try {
            // Create a 1-row DMatrix from the feature array
            dMatrix = new DMatrix(featureVector, 1, featureVector.length, Float.NaN);

            Booster currentModel = activeModel.get();

            // predict() returns a 2D array: float[rowIndex][predictionValueIndex]
            float[][] predictions = currentModel.predict(dMatrix);

            // For regression, the result is in [0][0]
            // NOTE: We use Log-Scaling to optimize for relative error instead
            double logPrediction = predictions[0][0];

            return (long) Math.expm1(logPrediction);

        } catch (XGBoostError e) {
            System.err.println("XGBoost prediction failed: " + e.getMessage());
            // TODO: If inference fails, what do we do? Return some arbitrary cost or retry
            // later?
            return -1;
        } finally {
            if (dMatrix != null) {
                dMatrix.dispose();
            }
        }
    }

    public void updateCache(Params params, long trueComplexity) {
        // NOTE: trueComplexity is calculated from the javassist metrics
        similarityCache.put(params.toFuzzyCacheKey(), trueComplexity);
    }

    public void hotSwapModel(String newModelPath) throws XGBoostError {
        Booster newModel = XGBoost.loadModel(newModelPath);
        Booster oldModel = this.activeModel.getAndSet(newModel);

        if (oldModel != null) {
            oldModel.dispose();
        }
        System.out.println("XGBoost model hot-swapped for " + workloadId);
    }
}