package pt.ulisboa.tecnico.cnv.loadbalancer.model.params;

import java.util.Map;

import pt.ulisboa.tecnico.cnv.metrics.Params;
import pt.ulisboa.tecnico.cnv.metrics.ParamsFactory;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public class GrayscottParams implements Params {
    private final Integer size;
    private final Integer maxIterations;
    private final Double F;
    private final Double K;
    private final Boolean stopOnExtinction;
    private final String seedMode;

    private static final int FUZZY_BUCKET_SZ_SIZE = 10;
    private static final int FUZZY_BUCKET_ITERS_SIZE = 100;

    GrayscottParams(
            Integer size,
            Integer maxIterations,
            Double F,
            Double K,
            Boolean stopOnExtinction,
            String seedMode) {
        this.size = size;
        this.maxIterations = maxIterations;
        this.F = F;
        this.K = K;
        this.stopOnExtinction = stopOnExtinction;
        this.seedMode = seedMode;
    }

    GrayscottParams(
            String size,
            String maxIterations,
            String F,
            String K,
            String stopOnExtinction,
            String seedMode) throws NumberFormatException {
        this(
                Integer.valueOf(size),
                Integer.valueOf(maxIterations),
                Double.valueOf(F),
                Double.valueOf(K),
                Boolean.valueOf(stopOnExtinction),
                seedMode);
    }

    @Override
    public String workload() {
        return "grayscott";
    }

    @Override
    public String toJson() {
        return String.format(
                "{\"size\" : \"%d\", \"maxIterations\" : \"%d\", \"f\" : \"%f\", \"k\" : \"%f\", \"stopOnExtinction\" : \"%b\", \"seedMode\" : \"%s\"}",
                size, maxIterations, F, K, stopOnExtinction, seedMode);
    }

    @Override
    public float[] toFeatureVector() {
        float seedModeFloat = 0.0f; // Default to center
        if ("ring".equalsIgnoreCase(seedMode))
            seedModeFloat = 1.0f;
        else if ("stripe".equalsIgnoreCase(seedMode))
            seedModeFloat = 2.0f;

        return new float[] {
                size.floatValue(),
                maxIterations.floatValue(),
                F.floatValue(),
                K.floatValue(),
                stopOnExtinction ? 1.0f : 0.0f,
                seedModeFloat
        };
    }

    @Override
    public String toFuzzyCacheKey() {
        int sizeBucket = (size / FUZZY_BUCKET_SZ_SIZE) * FUZZY_BUCKET_SZ_SIZE;
        int itersBucket = (maxIterations / FUZZY_BUCKET_ITERS_SIZE) * FUZZY_BUCKET_ITERS_SIZE;

        String Fbucket = String.format("%.2f", F);
        String Kbucket = String.format("%.2f", K);

        return String.format("%s:%d|%d|%s|%s|%b|%s", workload(), sizeBucket, itersBucket, Fbucket, Kbucket,
                stopOnExtinction, seedMode);
    }

    public static Factory getFactory() {
        return Factory.instance;
    }

    public static class Factory implements ParamsFactory<GrayscottParams> {
        private static final Factory instance = new Factory();

        private Factory() {
        }

        @Override
        public String workload() {
            return "grayscott";
        }

        @Override
        public long complexityHeuristic(Map<String, Long> rawMetrics) {
            long instructions = rawMetrics.getOrDefault("ninsts", 0L);
            long memoryAccesses = rawMetrics.getOrDefault("ninsts_memory", 0L);

            // Learned regression fitting instructions and memoryaccesses to execution time
            // (us)
            return (long) (-0.0412899 * (instructions - memoryAccesses) + 1.87224 * memoryAccesses + 8037490.82)
                    / 1_000L;
        }

        @Override
        public GrayscottParams fromReq(Map<String, String> params) throws NumberFormatException {
            return new GrayscottParams(
                    params.getOrDefault("size", "256"),
                    params.getOrDefault("maxIterations", "5000"),
                    params.getOrDefault("f", "0.030"),
                    params.getOrDefault("k", "0.062"),
                    params.getOrDefault("stopOnExtinction", "false"),
                    params.getOrDefault("seedMode", "center"));
        }

        @Override
        public GrayscottParams fromDDB(Map<String, AttributeValue> params) throws NumberFormatException {
            return new GrayscottParams(
                    params.get("size").s(),
                    params.get("maxIterations").s(),
                    params.get("f").s(),
                    params.get("k").s(),
                    params.get("stopOnExtinction").s(),
                    params.get("seedMode").s());
        }

    }
}
