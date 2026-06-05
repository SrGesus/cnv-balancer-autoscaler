package pt.ulisboa.tecnico.cnv.metrics;

import java.util.Map;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public interface ParamsFactory<T extends Params> {
    String workload();

    public long complexityRegression(Map<String, Long> rawMetrics);

    // HTTP Request
    T fromReq(Map<String, String> params) throws NumberFormatException;

    // DDB Query
    T fromDDB(Map<String, AttributeValue> params) throws NumberFormatException;
}
