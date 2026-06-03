package pt.ulisboa.tecnico.cnv.metrics;

import java.util.Map;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public class FractalsParams implements Params {
    public final Integer width;
    public final Integer height;
    public final Integer iterations;

    FractalsParams(Integer width, Integer height, Integer iterations) {
        this.width = width;
        this.height = height;
        this.iterations = iterations;
    }

    @Override
    public String workload() {
        return "fractals";
    }

    @Override
    public String toJson() {
        return String.format("{\"w\": \"%d\", \"h\": \"%d\", \"iterations\": \"%d\"}", width, height, iterations);
    }

    public static class Factory implements ParamsFactory<FractalsParams> {
        public static final Factory instance = new Factory();

        private Factory() {
        }

        @Override
        public String workload() {
            return "fractals";
        }

        @Override
        public FractalsParams fromReq(Map<String, String> params) throws NumberFormatException {
            return new FractalsParams(
                    Integer.valueOf(params.getOrDefault("w", "800")),
                    Integer.valueOf(params.getOrDefault("h", "600")),
                    Integer.valueOf(params.getOrDefault("iterations", "100")));
        }

        @Override
        public FractalsParams fromDDB(Map<String, AttributeValue> params) throws NumberFormatException  {
            return new FractalsParams(
                    Integer.valueOf(params.get("w").s()),
                    Integer.valueOf(params.get("h").s()),
                    Integer.valueOf(params.get("iterations").s()));
        }
    }
}
