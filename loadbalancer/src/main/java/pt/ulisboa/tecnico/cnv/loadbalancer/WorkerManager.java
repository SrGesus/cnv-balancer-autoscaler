package pt.ulisboa.tecnico.cnv.loadbalancer;

import pt.ulisboa.tecnico.cnv.metrics.MetricsStorageSystem;
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.services.ec2.Ec2Client;

public class WorkerManager {
    private Ec2Client ec2Client = Ec2Client
            .builder()
            .region(MetricsStorageSystem.REGION)
            .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
            .build();
    
}
