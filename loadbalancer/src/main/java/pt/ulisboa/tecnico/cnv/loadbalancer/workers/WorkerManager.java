package pt.ulisboa.tecnico.cnv.loadbalancer.workers;

import java.util.ArrayList;
import java.util.List;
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

    private final Double maxWorkerComplexity;

    public WorkerManager(Double maxWorkerComplexity) {
        this.maxWorkerComplexity = maxWorkerComplexity;
        if (AMI_ID == null) {
            System.err.println("[%s]: AWS_AMI_ID env var is missing, AutoScaler will not work without an image id.");
        }
    }

    public List<Worker> getReadyWorkers() {
        List<Worker> readyWorkers = new ArrayList<>(this.workers.size());

        for (Worker w : workers.values()) {
            if (w.getState() == Worker.State.READY) {
                readyWorkers.add(w);
            }
        }
        return readyWorkers;
    }

    public static class Worker {
        private State state;

        // TODO: Somehow keep track of pending requests and their complexity and
        // progress
        // so we can estimate totalComplexity in this worker

        public Worker(State state) {
            this.state = state;
        }

        public static enum State {
            PENDING,
            READY,
            NOT_HEALTHY, // TODO: Differentiate between ready and not healthy
            DRAINING,
        }

        public State getState() {
            return this.state;
        }

        public Double getComplexity() {
            // TODO: keep track of complexity in worker
            return 0D;
        }

        public void setDraining() {
            this.state = State.DRAINING;
        }

        public boolean isDraining() {
            return this.state == State.DRAINING;
        }

        public void setActive() {
            this.state = State.READY;
        }

        public boolean isReady() {
            return this.state == State.READY;
        }

        public void setPending() {
            this.state = State.PENDING;
        }

        public boolean isPending() {
            return this.state == State.PENDING;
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
                            Worker w = workers.get(instanceId);
                            if (w.isPending())
                                w.setActive();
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
                        System.err.println(String.format("[%s]: Unknown instance state: %s - doing nothing",
                                WorkerManager.class.getSimpleName(), instance.state().nameAsString()));
                        break;
                }
                /*
                 * Non-Present workers are not removed. This is reasoned as alright
                 * since terminated workers should be present for one hour, the load
                 * balancer should have removed them by then.
                 */
            }
        }
    }

    /**
     * Get least busy worker from a given list of workers
     * @param workers to consider
     * @return least busy worker, or null if workers is empty
     */
    public static Worker leastBusyWorker(List<Worker> workers) {
        if (workers == null || workers.isEmpty()) {
            return null;
        }

        Worker leastComplexWorker = workers.get(0);
        for (Worker worker : workers) {
            // If there's a pending worker just return it! It surely has no requests!
            // NOTE: in this project we're assuming a non-replicated loadbalancer!!!
            if (worker.isPending()) {
                return worker;
            }
            if (worker.getComplexity() < leastComplexWorker.getComplexity()) {
                leastComplexWorker = worker;
            }
        }
        return leastComplexWorker;
    }

    /**
     * Get least busy ready worker
     * @return least busy ready worker, or null if no worker is ready
     */
    public Worker leastBusyWorker() {
        return leastBusyWorker(getReadyWorkers());
    }

    /**
     * Should probably be run periodically
     */
    public synchronized void scaleToDesired() {
        refreshWorkers();
        List<Worker> readyOrPendingWorkers = new ArrayList<>();
        List<Worker> drainingWorkers = new ArrayList<>();
        for (Worker w : this.workers.values()) {
            if (w.isDraining()) {
                drainingWorkers.add(w);
            } else {
                readyOrPendingWorkers.add(w);
            }
        }
        if (readyOrPendingWorkers.size() > desired) {
            // Drain least complex workers
            for (int i = 0; i < readyOrPendingWorkers.size() - desired; i++) {
                Worker w = leastBusyWorker(readyOrPendingWorkers);
                readyOrPendingWorkers.remove(w);
                w.setDraining();
            }
        } else if (readyOrPendingWorkers.size() < desired) {
            // Unretire draining workers
            for (Worker w : drainingWorkers) {
                if (readyOrPendingWorkers.size() >= desired)
                    break;
                readyOrPendingWorkers.add(w);
                w.setActive();
            }
            // Start new workers
            // TODO
        }
    }

    public synchronized void scaleUp() {
        desired += 1;
        scaleToDesired();
    }

    public synchronized void scaleDown() {
        desired -= 1;
        scaleToDesired();
    }

}
