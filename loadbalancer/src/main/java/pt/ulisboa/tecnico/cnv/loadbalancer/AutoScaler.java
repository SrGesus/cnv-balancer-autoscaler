package pt.ulisboa.tecnico.cnv.loadbalancer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.RunInstancesRequest;
import software.amazon.awssdk.services.ec2.model.RunInstancesResponse;
import software.amazon.awssdk.services.ec2.model.TerminateInstancesRequest;

import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager;

public class AutoScaler {
    private final WorkerManager workerManager;

    private static final Integer SCALE_FREQUENCY = 10; // In seconds
    private ScheduledExecutorService scheduledExecutor = Executors.newSingleThreadScheduledExecutor();

    // Constants for pricing (adjust based on your AWS region/tier)
    private static final float LAMBDA_PRICE_PER_UNIT = 0.0000166667f;
    private static final float EC2_PRICE_PER_MINUTE = 0.0001736f; // example for t3.micro

    public AutoScaler(WorkerManager workerManager) {
        this.workerManager = workerManager;
    }

    public void setupBatchTimer() {
        scheduledExecutor.scheduleAtFixedRate(this::scale, 10, SCALE_FREQUENCY, TimeUnit.SECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(scheduledExecutor::shutdown));
    }

    public void scale() {
        try {
            long totalComplexity = workerManager.getTotalComplexity();

            long v = workerManager.getMaxWorkerComplexity();
            int n = workerManager.getDesired();

            double cLambda = getLambdaCost();
            double cEc2 = getVMCost();

            if (cLambda > cEc2 && totalComplexity > v * (n + 1)) {
                System.err.println(String.format("[%s] Scaling up because %f > %f", "AutoScaler", cLambda, cEc2));
                workerManager.scaleUp();
            } else if (totalComplexity < v * (n - 1)) {
                System.err.println(String.format("[%s] Scaling down because %d < %d * (%d - 1)", "AutoScaler", totalComplexity, v, n));
                workerManager.scaleDown();
            } else {
                System.err.println(String.format("[%s] No Action. Total complexity is %d", "AutoScaler", totalComplexity));
                workerManager.scaleToDesired();
            }
        } catch (Exception e) {
            e.printStackTrace();
            throw e;
        }
    }

    public double getLambdaCost() {
        // Cλ = estimated complexity routed to lambda * lambda price
        return (double) (workerManager.getLambdaRoutedComplexity() / 1_000_000.0* LAMBDA_PRICE_PER_UNIT);
    }

    public double getVMCost() {
        // Cec2 = Number of VMs * EC2 price
        return (double) (workerManager.getReadyWorkers().size() * EC2_PRICE_PER_MINUTE / 60.0);
    }
}
