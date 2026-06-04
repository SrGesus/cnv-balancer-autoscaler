package pt.ulisboa.tecnico.cnv.loadbalancer.model.params;

import java.util.Map;

import pt.ulisboa.tecnico.cnv.metrics.Params;
import pt.ulisboa.tecnico.cnv.metrics.ParamsFactory;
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

    public static Factory getFactory() { return Factory.instance; }

    public static class Factory implements ParamsFactory<FractalsParams> {
        private static final Factory instance = new Factory();

        private Factory() {
        }

        @Override
        public String workload() {
            return "fractals";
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
