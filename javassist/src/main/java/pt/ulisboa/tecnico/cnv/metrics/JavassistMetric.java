package pt.ulisboa.tecnico.cnv.metrics;

import java.util.Map;

public interface JavassistMetric {
    public String workload();
    public Map<String, String> params();
    public Map<String, Long> metrics();
}
