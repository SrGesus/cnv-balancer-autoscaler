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

    public static Factory getFactory() { return Factory.instance; }

    public static class Factory implements ParamsFactory<DnaParams> {
        private static final Factory instance = new Factory();

        private Factory() {
        }

        @Override
        public String workload() {
            return "dna";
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
