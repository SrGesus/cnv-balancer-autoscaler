package pt.ulisboa.tecnico.cnv.metrics;

import java.util.HashMap;
import java.util.Map;

import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public class StoredMetric<T extends Params> {
    public final T params;
    public final Map<String, Long> metrics;

    public StoredMetric(T params, Map<String, AttributeValue> metrics) {
        this.params = params;
        this.metrics = new HashMap<>();
        for (Map.Entry<String, AttributeValue> entry : metrics.entrySet()) {
            this.metrics.put(entry.getKey(), Long.valueOf(entry.getValue().n()));
        }
    }
}
