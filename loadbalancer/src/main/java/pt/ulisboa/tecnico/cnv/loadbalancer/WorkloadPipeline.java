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
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class WorkloadPipeline {

    private final String workloadId;
    private final Cache<String, Long> similarityCache;

    private Booster activeModel;
    private final ReentrantReadWriteLock rwLock = new ReentrantReadWriteLock();

    private static final double EMA_RATE = 0.3;

    public WorkloadPipeline(String workloadId, String initialModelPath)
            throws XGBoostError {
        this.workloadId = workloadId;

        this.similarityCache = Caffeine.newBuilder()
                .maximumSize(128)
                .expireAfterWrite(5, TimeUnit.MINUTES)
                .build();

        // Load the initial pre-trained model
        this.activeModel = XGBoost.loadModel(initialModelPath);
        this.activeModel.setParam("nthread", 1);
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

        rwLock.readLock().lock();
        try {
            // Create a 1-row DMatrix from the feature array
            dMatrix = new DMatrix(featureVector, 1, featureVector.length, Float.NaN);

            Booster currentModel = activeModel;

            // predict() returns a 2D array: float[rowIndex][predictionValueIndex]
            float[][] predictions = currentModel.predict(dMatrix);

            // For regression, the result is in [0][0]
            // NOTE: We use Log-Scaling to optimize for relative error instead
            double logPrediction = predictions[0][0];

            return (long) Math.expm1(logPrediction);

        } catch (XGBoostError e) {
            System.err.println("XGBoost prediction failed: " + e.getMessage());
            return -1;
        } finally {
            rwLock.readLock().unlock();
            if (dMatrix != null) {
                dMatrix.dispose();
            }
        }
    }

    public void updateCache(Params params, long trueComplexity) {
        String key = params.toFuzzyCacheKey();

        similarityCache.asMap().compute(key, (k, existingComplexity) -> {

            // If the key is not in the cache yet, just store the exact new value
            if (existingComplexity == null) {
                return trueComplexity;
            }

            // If it exists, calculate the Exponential Moving Average (EMA)
            double historicalWeight = existingComplexity * (1.0 - EMA_RATE);
            double newWeight = trueComplexity * EMA_RATE;

            return (long) (historicalWeight + newWeight);
        });
    }

    public void hotSwapModel(String newModelPath) throws XGBoostError {
        Booster newModel = XGBoost.loadModel(newModelPath);

        rwLock.writeLock().lock();
        try {
            Booster oldModel = this.activeModel;
            this.activeModel = newModel;

            if (oldModel != null) {
                oldModel.dispose();
            }
            System.out.println("XGBoost model hot-swapped for " + workloadId);
        } finally {
            rwLock.writeLock().unlock();
        }

    }
}