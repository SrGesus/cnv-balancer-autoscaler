package pt.ulisboa.tecnico.cnv.metrics;

import java.util.Map;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public interface Params {
    public String workload();

    public String toJson();

    float[] toFeatureVector();

    String toFuzzyCacheKey();
}
