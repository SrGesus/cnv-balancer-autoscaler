package pt.ulisboa.tecnico.cnv.loadbalancer.model.params;

import java.util.Map;

import pt.ulisboa.tecnico.cnv.metrics.Params;
import pt.ulisboa.tecnico.cnv.metrics.ParamsFactory;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public class DnaParams implements Params {
    private final String seq1;
    private final String seq2;
    private final Integer minLength;
    private final Boolean stopOnFirst;

    private static final int FUZZY_BUCKET_SEQ_SIZE = 10;
    private static final int FUZZY_BUCKET_MIN_LENGTH_SIZE = 10;

    DnaParams(String seq1, String seq2, Integer minLength, Boolean stopOnFirst) {
        this.seq1 = seq1;
        this.seq2 = seq2;
        this.minLength = minLength;
        this.stopOnFirst = stopOnFirst;
    }

    DnaParams(String seq1, String seq2, String minLength, String stopOnFirst) throws NumberFormatException {
        this(
                seq1,
                seq2,
                Integer.valueOf(minLength),
                Boolean.valueOf(stopOnFirst));
    }

    @Override
    public String workload() {
        return "dna";
    }

    @Override
    public String toJson() {
        return String.format("{\"seq1\" : \"%s\", \"seq2\" : \"%s\", \"minLength\" : \"%s\", \"stopOnFirst\" : \"%b\"}",
                seq1, seq2, minLength, stopOnFirst);
    }

    @Override
    public float[] toFeatureVector() {
        // Only get the sequence after the ":"
        int seq1Size = seq1.split(":")[1].length();
        int seq2Size = seq2.split(":")[1].length();

        // We will encode the sequence size instead, it's much more efficient.
        return new float[] {
                ((float) seq1Size),
                ((float) seq2Size),
                minLength.floatValue(),
                stopOnFirst ? 1.0f : 0.0f
        };
    }

    @Override
    public String toFuzzyCacheKey() {
        int seq1Size = seq1.split(":")[1].length();
        int seq2Size = seq2.split(":")[1].length();

        int seq1Bucket = (seq1Size / FUZZY_BUCKET_SEQ_SIZE) * FUZZY_BUCKET_SEQ_SIZE;
        int seq2Bucket = (seq2Size / FUZZY_BUCKET_SEQ_SIZE) * FUZZY_BUCKET_SEQ_SIZE;

        int minLengthBucket = (minLength / FUZZY_BUCKET_MIN_LENGTH_SIZE) * FUZZY_BUCKET_MIN_LENGTH_SIZE;

        return String.format("%s:%d|%d|%d|%b", workload(), seq1Bucket, seq2Bucket, minLengthBucket, stopOnFirst);
    }

    public static Factory getFactory() {
        return Factory.instance;
    }

    public static class Factory implements ParamsFactory<DnaParams> {
        private static final Factory instance = new Factory();

        private Factory() {
        }

        @Override
        public String workload() {
            return "dna";
        }

        @Override
        public long complexityRegression(Map<String, Long> rawMetrics) {
            long instructions = rawMetrics.getOrDefault("ninsts", 0L);
            long memoryAccesses = rawMetrics.getOrDefault("ninsts_memory", 0L);

            // Learned regression fitting instructions and memoryaccesses to execution time
            // (us)
            return (long) (1.14229 * (instructions - memoryAccesses) - 42458.14672 * memoryAccesses
                    + 39356483.7651) / 1_000L;
        }

        @Override
        public DnaParams fromReq(Map<String, String> params) throws NumberFormatException {
            return new DnaParams(
                    params.getOrDefault("seq1", "seq1:ATGC"),
                    params.getOrDefault("seq2", "seq2:ATGC"),
                    params.getOrDefault("minLength", "1"),
                    params.getOrDefault("stopOnFirst", "false"));
        }

        @Override
        public DnaParams fromDDB(Map<String, AttributeValue> params) throws NumberFormatException {
            return new DnaParams(
                    params.get("seq1").s(),
                    params.get("seq2").s(),
                    params.get("minLength").s(),
                    params.get("stopOnFirst").s());
        }
    }
}
