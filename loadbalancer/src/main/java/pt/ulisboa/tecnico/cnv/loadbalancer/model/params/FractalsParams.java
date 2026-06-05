package pt.ulisboa.tecnico.cnv.loadbalancer.model.params;

import java.util.Map;

import pt.ulisboa.tecnico.cnv.metrics.Params;
import pt.ulisboa.tecnico.cnv.metrics.ParamsFactory;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public class FractalsParams implements Params {
    public final Integer width;
    public final Integer height;
    public final Integer iterations;

    private static final int FUZZY_BUCKET_CANVAS_SIZE = 100;
    private static final int FUZZY_BUCKET_ITERS_SIZE = 5;

    FractalsParams(Integer width, Integer height, Integer iterations) {
        this.width = width;
        this.height = height;
        this.iterations = iterations;
    }

    FractalsParams(String width, String height, String iterations) throws NumberFormatException {
        this(
                Integer.valueOf(width),
                Integer.valueOf(height),
                Integer.valueOf(iterations));
    }

    @Override
    public String workload() {
        return "fractals";
    }

    @Override
    public String toJson() {
        return String.format("{\"w\": \"%d\", \"h\": \"%d\", \"iterations\": \"%d\"}", width, height, iterations);
    }

    @Override
    public float[] toFeatureVector() {
        // We can compress the feature vector, considering the computation is directly
        // proportional to the canvas size
        // TODO: Maybe we can even compress everything: w * h * i
        int compoundSize = width * height;

        return new float[] {
                ((float) compoundSize),
                iterations.floatValue()
        };
    }

    @Override
    public String toFuzzyCacheKey() {
        int widthBucket = (width / FUZZY_BUCKET_CANVAS_SIZE) * FUZZY_BUCKET_CANVAS_SIZE;
        int heightBucket = (height / FUZZY_BUCKET_CANVAS_SIZE) * FUZZY_BUCKET_CANVAS_SIZE;

        // We noticed the amount of true iterations is correlated with the size of the
        // canvas
        // We didn't collect enough data to build a robust logarithmic progression (ours
        // only achieved R^2 = 0.72)
        // So we tweaked the intercept value to create a reasonable upper bound
        long iterCeiling = (long) (97.65898 * Math.max(width, height) + 120);
        long itersBucket = 0;

        if (iterations > iterCeiling)
            itersBucket = iterCeiling;
        else
            itersBucket = (iterations / FUZZY_BUCKET_ITERS_SIZE) * FUZZY_BUCKET_ITERS_SIZE;

        return String.format("%s:%d|%d|%d", workload(), widthBucket, heightBucket, itersBucket);
    }

    public static Factory getFactory() {
        return Factory.instance;
    }

    public static class Factory implements ParamsFactory<FractalsParams> {
        private static final Factory instance = new Factory();

        private Factory() {
        }

        @Override
        public String workload() {
            return "fractals";
        }

        @Override
        public long complexityRegression(Map<String, Long> rawMetrics) {
            long instructions = rawMetrics.getOrDefault("ninsts", 0L);
            long memoryAccesses = rawMetrics.getOrDefault("ninsts_memory", 0L);

            // Learned regression fitting instructions and memoryaccesses to execution time
            // (us)
            return (long) (3.33579 * (instructions - memoryAccesses) - 101.9368 * memoryAccesses + 11038646.7) / 1_000L;
        }

        @Override
        public FractalsParams fromReq(Map<String, String> params) throws NumberFormatException {
            return new FractalsParams(
                    params.getOrDefault("w", "800"),
                    params.getOrDefault("h", "600"),
                    params.getOrDefault("iterations", "100"));
        }

        @Override
        public FractalsParams fromDDB(Map<String, AttributeValue> params) throws NumberFormatException {
            return new FractalsParams(
                    params.get("w").s(),
                    params.get("h").s(),
                    params.get("iterations").s());
        }
    }
}
