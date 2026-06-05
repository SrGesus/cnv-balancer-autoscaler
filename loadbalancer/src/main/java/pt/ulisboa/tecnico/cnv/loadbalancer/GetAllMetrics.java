package pt.ulisboa.tecnico.cnv.loadbalancer;

import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.DnaParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.FractalsParams;
import pt.ulisboa.tecnico.cnv.loadbalancer.model.params.GrayscottParams;
import pt.ulisboa.tecnico.cnv.metrics.MetricsStorageSystem;

public class GetAllMetrics {
    public static void main(String[] args) {
        MetricsStorageSystem.createTableIfNotExists();
        MetricsStorageSystem.queryRange(FractalsParams.getFactory());
        MetricsStorageSystem.queryRange(DnaParams.getFactory());
        MetricsStorageSystem.queryRange(GrayscottParams.getFactory());
    }
}
