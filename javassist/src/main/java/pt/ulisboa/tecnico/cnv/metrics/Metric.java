package pt.ulisboa.tecnico.cnv.metrics;

import java.util.Map;

public interface Metric {
    public String workload();
    public Map<String, String> params();
    public Map<String, Long> metrics();
}