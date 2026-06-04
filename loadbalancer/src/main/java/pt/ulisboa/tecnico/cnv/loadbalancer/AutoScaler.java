package pt.ulisboa.tecnico.cnv.loadbalancer;

import java.util.ArrayList;
import java.util.List;

import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.RunInstancesRequest;
import software.amazon.awssdk.services.ec2.model.RunInstancesResponse;
import software.amazon.awssdk.services.ec2.model.TerminateInstancesRequest;

import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager;


public class AutoScaler {
    private final LoadBalancer loadBalancer;
    private final WorkerManager workerManager;

    // Constants for pricing (adjust based on your AWS region/tier)
    private static final float LAMBDA_PRICE_PER_UNIT = 0.0000166667f; 
    private static final float EC2_PRICE_PER_MINUTE = 0.0001736f; // example for t3.micro

    public AutoScaler(LoadBalancer loadBalancer) {
        this.loadBalancer = loadBalancer;
        this.workerManager = new WorkerManager(10.0); // Placeholder value for max workers per instance
    }

    public void scale() {
        double cLambda = getLambdaCost();
        double cEc2 = getVMCost();
        
        double totalComplexity = workerManager.getTotalComplexity();

        double v = workerManager.getMaxWorkerComplexity();
        int n = workerManager.getReadyWorkers().size();

        if (cLambda > cEc2) {
            workerManager.scaleUp();
        } else if (totalComplexity > v * (n - 1)) {
            workerManager.scaleDown();
        }
    }

    public double getLambdaCost() {
        // Cλ = estimated complexity routed to lambda * lambda price
        return (double) (workerManager.getLambdaRoutedComplexity() * LAMBDA_PRICE_PER_UNIT);
    }

    public double getVMCost() {
        // Cec2 = Number of VMs * EC2 price
        return (double) (workerManager.getReadyWorkers().size() * EC2_PRICE_PER_MINUTE);
    }
}
