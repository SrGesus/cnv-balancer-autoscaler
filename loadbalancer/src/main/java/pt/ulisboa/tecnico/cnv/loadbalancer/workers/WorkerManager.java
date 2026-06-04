package pt.ulisboa.tecnico.cnv.loadbalancer.workers;

import java.util.concurrent.ConcurrentHashMap;

import pt.ulisboa.tecnico.cnv.loadbalancer.workers.WorkerManager.Worker.State;
import pt.ulisboa.tecnico.cnv.metrics.MetricsStorageSystem;
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.DescribeInstancesRequest;
import software.amazon.awssdk.services.ec2.model.DescribeInstancesResponse;
import software.amazon.awssdk.services.ec2.model.Filter;
import software.amazon.awssdk.services.ec2.model.Instance;
import software.amazon.awssdk.services.ec2.model.InstanceStateName;
import software.amazon.awssdk.services.ec2.model.Reservation;

public class WorkerManager {
    private Ec2Client ec2Client = Ec2Client
            .builder()
            .region(MetricsStorageSystem.REGION)
            .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
            .build();
    private ConcurrentHashMap<String, Worker> workers = new ConcurrentHashMap<>();
    private Integer desired = 1;

    // Environment variables
    private static final String AMI_ID = System.getenv("AWS_AMI_ID");
    private static final String INSTANCE_TYPE = "t3.micro";
    private static final String KEYPAIR_NAME = System.getenv("AWS_KEYPAIR_NAME");
    private static final String SECURITY_GROUP = System.getenv("AWS_SECURITY_GROUP");

    public WorkerManager() {
        if (AMI_ID == null) {
            System.err.println("[%s]: AWS_AMI_ID env var is set to null, AutoScaler will not work without image id.");
        }
    }

    public static class Worker {
        private State state;

        public Worker(State state) {
            this.state = state;
        }

        public static enum State {
            PENDING,
            ACTIVE,
            DRAINING,
        }

        public void setRunning() {
            if (state == State.PENDING) {
                state = State.ACTIVE;
            }
        }

        public void setPending() {
            state = State.PENDING;
        }
    }

    public synchronized void refreshWorkers() {
        DescribeInstancesRequest request = DescribeInstancesRequest.builder()
                .filters(
                        Filter.builder()
                                .name("image-id")
                                .values(AMI_ID)
                                .build())
                .build();

            // Paginate through all instances
            DescribeInstancesResponse response = ec2Client.describeInstances(request);
            for (Reservation reservation : response.reservations()) {
                for (Instance instance : reservation.instances()) {
                    String instanceId = instance.instanceId();
                    InstanceStateName instanceState = instance.state().name();

                    switch (instanceState) {
                        case PENDING:
                            if (workers.containsKey(instanceId)) {
                                workers.get(instanceId).setPending();
                            } else {
                                workers.put(instanceId, new Worker(State.PENDING));
                            }
                            break;
                        case RUNNING:
                            if (workers.containsKey(instanceId)) {
                                workers.get(instanceId).setRunning();
                            }
                            break;
                        case SHUTTING_DOWN:
                        case STOPPED:
                        case STOPPING:
                        case TERMINATED:
                            // If stopped or stopping or terminating remove from list
                            workers.remove(instanceId);
                            break;
                        // Unknown
                        default:
                            System.err.println(String.format("[%s]: Unknown instance state: %s - doing nothing", WorkerManager.class.getSimpleName(), instance.state().nameAsString()));
                            break;
                    }
                }
            }
    }


    public void scaleUp() {

    }

    public void scaleDown() {

    }

}
