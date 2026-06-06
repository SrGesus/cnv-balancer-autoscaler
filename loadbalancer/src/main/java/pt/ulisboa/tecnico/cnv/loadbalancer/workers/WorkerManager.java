package pt.ulisboa.tecnico.cnv.loadbalancer.workers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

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
import software.amazon.awssdk.services.ec2.model.RunInstancesRequest;
import software.amazon.awssdk.services.ec2.model.RunInstancesResponse;
import software.amazon.awssdk.services.ec2.model.TerminateInstancesRequest;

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

    private final Long maxWorkerComplexity;
    // keep track of complexity routed to lambda for cost estimation
    private Long lambdaRoutedComplexity = 0L;

    public WorkerManager(Long maxWorkerComplexity) {
        this.maxWorkerComplexity = maxWorkerComplexity;
        if (AMI_ID == null) {
            System.err.println(
                    "[%s]: AWS_AMI_ID env var is missing, WorkerManager will not work properly without an image id.");
        }
    }

    public Integer getDesired() {
        return desired;
    }

    public synchronized List<Worker> getReadyWorkers() {
        List<Worker> readyWorkers = new ArrayList<>(this.workers.size());

        for (Worker w : workers.values()) {
            if (w.getState() == Worker.State.READY) {
                readyWorkers.add(w);
            }
        }
        return readyWorkers;
    }

    public Long getMaxWorkerComplexity() {
        return maxWorkerComplexity;
    }

    public synchronized void addLambdaRoutedComplexity(Long complexity) {
        this.lambdaRoutedComplexity += complexity;
    }

    public synchronized Long getLambdaRoutedComplexity() {
        return this.lambdaRoutedComplexity;
    }

    public List<Worker> getHealthyWorkers() {
        return workers.values().stream()
                .filter(w -> w.isReady())
                .collect(Collectors.toList());
    }

    public static class Worker {
        private State state;
        private Instance instance;
        private Long complexity = 0L;

        public Worker(State state, Instance instance) {
            this.state = state;
            this.instance = instance;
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

        public Instance getInstance() {
            return instance;
        }

        public void setInstance(Instance instance) {
            this.instance = instance;
        }

        public Long getComplexity() {
            return this.complexity;
        }

        public synchronized void addComplexity(Long cost) {
            this.complexity += cost;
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

        public void setUnhealthy() {
            this.state = State.NOT_HEALTHY;
        }

        public boolean isUnhealthy() {
            return this.state == State.NOT_HEALTHY;
        }

        public String getHost() {
            return instance.publicIpAddress() + ":8000";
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
                            Worker w = workers.get(instanceId);
                            w.setPending();
                            w.setInstance(instance);
                        } else {
                            workers.put(instanceId, new Worker(State.PENDING, instance));
                        }
                        System.out.println(String.format("[%s]: Pending worker %s", WorkerManager.class.getSimpleName(),
                                instance.privateDnsName()));
                        break;
                    case RUNNING:
                        if (workers.containsKey(instanceId)) {
                            Worker w = workers.get(instanceId);
                            if (w.isPending())
                                w.setActive();
                            w.setInstance(instance);
                            System.out.println(
                                    String.format("[%s]: Running worker %s is %s", WorkerManager.class.getSimpleName(),
                                            instance.privateDnsName(), w.getState().name()));
                        } else {
                            workers.put(instanceId, new Worker(State.READY, instance));
                            System.out.println(String.format("[%s]: Found new running worker",
                                    WorkerManager.class.getSimpleName(), instance.privateDnsName()));
                        }
                        break;
                    case SHUTTING_DOWN:
                    case STOPPED:
                    case STOPPING:
                    case TERMINATED:
                        // If stopped or stopping or terminating remove from list
                        workers.remove(instanceId);
                        // System.out.println(String.format("[%s]: Worker %s is %s", WorkerManager.class.getSimpleName(),
                        //        instance.privateDnsName(), instanceState.name()));
                        break;
                    // Unknown
                    default:
                        System.err.println(String.format("[%s]: Unknown instance state for %s: %s - doing nothing",
                                WorkerManager.class.getSimpleName(), instanceId, instance.state().nameAsString()));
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
     * 
     * @param workers to consider
     * @return least busy worker, or null if workers is empty
     */
    public static Worker getLeastBusyWorkerFromList(List<Worker> workers) {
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
     * 
     * @return least busy ready worker, or null if no worker is ready
     */
    public Worker getLeastBusyWorker() {
        return getLeastBusyWorkerFromList(getReadyWorkers());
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
        System.out.println(String.format("[%s]: Desired is %d, readyOrPending workers are %d, draining workers are %d!",
                WorkerManager.class.getSimpleName(), desired, readyOrPendingWorkers.size(), drainingWorkers.size()));
        if (readyOrPendingWorkers.size() > desired) {
            System.out.println(String.format("[%s]: Marking %d workers as draining...",
                    WorkerManager.class.getSimpleName(), readyOrPendingWorkers.size() - desired));
            // Drain least complex workers
            for (int i = 0; i < readyOrPendingWorkers.size() - desired; i++) {
                Worker w = getLeastBusyWorkerFromList(readyOrPendingWorkers);
                readyOrPendingWorkers.remove(w);
                w.setDraining();
            }
        } else if (readyOrPendingWorkers.size() < desired) {
            // Unretire draining workers
            System.out.println(
                    String.format("[%s]: Unretiring %d draining workers...", WorkerManager.class.getSimpleName(),
                            Math.min(drainingWorkers.size(), desired - readyOrPendingWorkers.size())));
            for (Worker w : drainingWorkers) {
                if (readyOrPendingWorkers.size() >= desired)
                    break;
                readyOrPendingWorkers.add(w);
                w.setActive();
            }
            Integer missing = desired - readyOrPendingWorkers.size();
            if (missing > 0) {
                System.out.println(String.format("[%s]: Starting %d new workers...",
                        WorkerManager.class.getSimpleName(), missing));
                // Start new workers
                createNewWorkers(missing);
            }
        }
        // Terminate drained workers with no requests
        terminateDrainedWorkers();
    }

    private synchronized void createNewWorkers(Integer count) {
        RunInstancesRequest runInstancesRequest = RunInstancesRequest.builder()
                .imageId(AMI_ID)
                .instanceType(INSTANCE_TYPE)
                .minCount(count)
                .maxCount(count)
                .keyName(KEYPAIR_NAME)
                .securityGroupIds(SECURITY_GROUP)
                .build();
        RunInstancesResponse runInstancesResponse = ec2Client.runInstances(runInstancesRequest);
        for (Instance instance : runInstancesResponse.instances()) {
            switch (instance.state().name()) {
                case PENDING:
                    // This is what is expected
                    workers.put(instance.instanceId(), new Worker(Worker.State.PENDING, instance));
                    System.out.println(String.format("[%s]: Create new running worker %s it is PENDING",
                            WorkerManager.class.getSimpleName(), instance.privateDnsName()));
                    break;
                case RUNNING:
                    // Ok so it's already running?
                    workers.put(instance.instanceId(), new Worker(Worker.State.READY, instance));
                    System.out.println(String.format("[%s]: Create new running worker %s it is RUNNING",
                            WorkerManager.class.getSimpleName(), instance.privateDnsName()));
                    break;
                case SHUTTING_DOWN:
                case STOPPED:
                case STOPPING:
                case TERMINATED:
                default:
                    // Unexpected, let's say it's pending?
                    workers.put(instance.instanceId(), new Worker(Worker.State.PENDING, instance));
                    System.err.println(String.format("[%s] UNEXPECTED STATE FROM CREATED WORKER: %s",
                            WorkerManager.class.getSimpleName(), instance.state().nameAsString()));
                    break;
            }
        }
    }

    /**
     * Lets safely terminate drained workers that have no active requests. Run
     * periodically.
     */
    public synchronized void terminateDrainedWorkers() {
        List<String> instancesToTerminate = new ArrayList<>();

        for (String instanceId : workers.keySet()) {
            Worker w = workers.get(instanceId);
            // Only terminate if DRAINING and no active requests (complexity == 0)
            if (w.isDraining() && w.getComplexity() == 0L) {
                instancesToTerminate.add(instanceId);
                workers.remove(instanceId);
            }
        }

        if (!instancesToTerminate.isEmpty()) {
            TerminateInstancesRequest terminateRequest = TerminateInstancesRequest.builder()
                    .instanceIds(instancesToTerminate)
                    .build();
            ec2Client.terminateInstances(terminateRequest);
            System.out.println("Safely terminated drained instances: " + instancesToTerminate);
        }
    }

    public long getTotalComplexity() {
        long totalComplexity = 0L;
        for (Worker w : workers.values()) {
            System.err.println(String.format("[%s] Worker %s has complexity %d",WorkerManager.class.getSimpleName(), w.instance.instanceId(), w.getComplexity()));
            totalComplexity += Math.min(w.getComplexity(), maxWorkerComplexity);
        }
        System.err.println(String.format("[%s] Lambdas have complexity %d",WorkerManager.class.getSimpleName(), lambdaRoutedComplexity));
        return totalComplexity + lambdaRoutedComplexity;
    }

    public synchronized void scaleUp() {
        desired += 1;
        scaleToDesired();
    }

    public synchronized void scaleDown() {
        if (desired > 1) {
            desired -= 1;
        }
        scaleToDesired();
    }

}
