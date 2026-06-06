package pt.ulisboa.tecnico.cnv.metrics;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import pt.ulisboa.tecnico.cnv.javassist.tools.ICount;
import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.waiters.WaiterResponse;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BatchWriteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.BatchWriteItemResponse;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ListTablesRequest;
import software.amazon.awssdk.services.dynamodb.model.ListTablesResponse;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughput;
import software.amazon.awssdk.services.dynamodb.model.PutRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.model.WriteRequest;
import software.amazon.awssdk.services.dynamodb.waiters.DynamoDbWaiter;

public class MetricsStorageSystem {
    public static final String TABLE_NAME = "metrics";
    public static final String PARTITION_KEY = "metrics_workload";
    public static final String SORT_KEY = "metrics_timestamp";
    public static final String PARAMS = "metrics_params";
    public static final String METRICS = "metrics_metrics";
    public static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSSSS'Z'")
            .withZone(ZoneOffset.UTC);
    public static final Map<String, String> lastAccessByWorkload = new ConcurrentHashMap<>();
    public static final Region REGION = Region.US_EAST_1;

    private static DynamoDbClient ddb = DynamoDbClient.builder()
            // This is for running DynamoDB locally
            // .endpointOverride(URI.create("http://localhost:8001"))
            .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
            .region(REGION)
            .build();
    // STATE
    private static final Integer MAX_BATCH_SIZE = 5; // Number of measurements
    private static final Integer BATCH_FREQUENCY = 5; // In seconds
    private static final ScheduledExecutorService scheduledExecutor = Executors.newSingleThreadScheduledExecutor();
    private static final List<WriteRequest> requestBuffer = new ArrayList<>(MAX_BATCH_SIZE);

    public static void setupBatchTimer() {
        scheduledExecutor.scheduleAtFixedRate(MetricsStorageSystem::clearBuffer, 10, BATCH_FREQUENCY, TimeUnit.SECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(scheduledExecutor::shutdown));
    }

    public static void registerMetric(JavassistMetric metric) {
        WriteRequest request = WriteRequest.builder()
                .putRequest(
                        PutRequest.builder()
                                .item(metricToItem(metric))
                                .build())
                .build();
        synchronized (requestBuffer) {
            requestBuffer.add(request);
            System.err.println(String.format("[%s]: Got %d metrics out of %d in buffer...",
                    MetricsStorageSystem.class.getSimpleName(), requestBuffer.size(), MAX_BATCH_SIZE));
            if (requestBuffer.size() >= MAX_BATCH_SIZE) {
                clearBuffer();
            }
        }
    }

    private static void clearBuffer() {
        synchronized (requestBuffer) {
            if (requestBuffer.size() > 0) {
                System.err.println(String.format("[%s] Clearing metrics buffer.", MetricsStorageSystem.class.getSimpleName()));
                putMetrics(requestBuffer);
                requestBuffer.clear();
            }
        }
    }

    public static void putMetrics(List<WriteRequest> metrics) {
        BatchWriteItemRequest request = BatchWriteItemRequest.builder().requestItems(Map.of(
                TABLE_NAME, metrics)).build();

        try {
            BatchWriteItemResponse response = ddb.batchWriteItem(request);
            System.out.println("BatchWriteItemRequest " + response.responseMetadata().requestId() + " consumed: "
                    + response.consumedCapacity());
        } catch (SdkException e) {
            System.err.println("Error batch writing metrics: " + e.getMessage());
            // No error handling we're just not writing if it fails rn
        }
    }

    public static <T extends Params> List<StoredMetric<T>> queryRange(ParamsFactory<T> paramsFactory) {
        QueryRequest request = QueryRequest.builder().tableName(TABLE_NAME)
                .expressionAttributeValues(Map.of(
                        ":partitionKey", s(paramsFactory.workload()),
                        ":startDate",
                        s(lastAccessByWorkload.getOrDefault(paramsFactory.workload(),
                                FORMATTER.format(LocalDateTime.MIN)))))
                .keyConditionExpression(
                        String.format("%s = :partitionKey AND %s > :startDate",
                                PARTITION_KEY, SORT_KEY))
                .limit(100)
                .build();
        List<StoredMetric<T>> metrics = new ArrayList<>();
        try {
            QueryResponse response = ddb.query(request);
            for (Map<String, AttributeValue> item : response.items()) {
                //System.out.println(
                //        String.format("Read %s metric @ %s", item.get(PARTITION_KEY).s(), item.get(SORT_KEY).s()));
                metrics.add(new StoredMetric<>(
                        paramsFactory.fromDDB(item.get(PARAMS).m()),
                        item.get(METRICS).m()));
            }
            // Update the last access date for this workload
            if (response.items().size() > 0) {
                lastAccessByWorkload.put(
                        paramsFactory.workload(), response
                                .items()
                                .get(response.items().size() - 1)
                                .get(SORT_KEY)
                                .s());
            } else {
                System.out.println(
                        String.format("[%s]: No new metrics available...", MetricsStorageSystem.class.getSimpleName()));
            }
        } catch (SdkException e) {
            System.err.println("Error querying metrics: " + e.getMessage());
        }
        return metrics;
    }

    public static void createTableIfNotExists() throws SdkException {
        // Early return if table already was created
        ListTablesResponse tableList = ddb.listTables(ListTablesRequest.builder().build());
        if (tableList.tableNames().contains(TABLE_NAME)) {
            return;
        }

        DynamoDbWaiter dbWaiter = ddb.waiter();

        CreateTableRequest request = CreateTableRequest.builder()
                .keySchema(
                        // Partition key - String with workload type, so we will query by
                        // workload which makes sense
                        KeySchemaElement.builder()
                                .attributeName(PARTITION_KEY)
                                .keyType(KeyType.HASH)
                                .build(),
                        // Sort key - String with date, we will be querying
                        // within a date range
                        KeySchemaElement.builder()
                                .attributeName(SORT_KEY)
                                .keyType(KeyType.RANGE)
                                .build())
                .attributeDefinitions(
                        AttributeDefinition.builder()
                                .attributeName(PARTITION_KEY)
                                .attributeType(ScalarAttributeType.S)
                                .build(),
                        AttributeDefinition.builder()
                                .attributeName(SORT_KEY)
                                .attributeType(ScalarAttributeType.S)
                                .build())
                // TODO: This was on lab-faas, revisit idk if its enough
                .provisionedThroughput(
                        ProvisionedThroughput.builder()
                                .readCapacityUnits(1L)
                                .writeCapacityUnits(1L)
                                .build())
                .tableName(TABLE_NAME)
                .build();

        try {
            ddb.createTable(request);
            DescribeTableRequest tableRequest = DescribeTableRequest.builder()
                    .tableName(TABLE_NAME)
                    .build();

            // Wait until the Amazon DynamoDB table is created.
            WaiterResponse<?> waiterResponse = dbWaiter.waitUntilTableExists(tableRequest);
            waiterResponse.matched().response().ifPresent(System.out::println);
        } catch (SdkException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } finally {
            dbWaiter.close();
        }
    }

    // ---------------------- MEASUREMENT METHODS FOR HANDLERS --------------------
    public static void startMeasurement(String workload, Map<String, String> params) {
        ICount.resetCount(workload, params);
    }

    public static void endMeasurement() {
        System.out.println("Start endMeasurement");
        ICount.printStatistics();
        ICount.Request instrumentRequest = ICount.requestThreadLocal.get();
        Class<?> c = ICount.class;

        registerMetric(instrumentRequest);

        File log = new File("./metrics.log");
        try {
            if (log.exists() == false) {
                log.createNewFile();
            }
            PrintWriter out = new PrintWriter(new FileWriter(log, true));
            out.append(String.format("[%s] Finished Request: %s %s", c.getSimpleName(),
                    instrumentRequest.workload, instrumentRequest.params));
            out.append(String.format("[%s] Number of executed methods: %s\n", c.getSimpleName(),
                    instrumentRequest.nmethods));
            out.append(String.format("[%s] Number of executed basic blocks: %s\n", c.getSimpleName(),
                    instrumentRequest.nblocks));
            out.append(String.format("[%s] Number of executed instructions: %s\n", c.getSimpleName(),
                    instrumentRequest.ninsts));
            out.append(
                    String.format("[%s] Number of executed memory instructions: %s\n", c.getSimpleName(),
                            instrumentRequest.ninsts_memory));
            out.close();
        } catch (IOException e) {
            System.out.println("An error occurred while writing metrics to file.");
            e.printStackTrace();
        }

        System.out.println("Finish endMeasurement");
    }

    // -------------------------------- HELPER METHODS ----------------------------
    private static AttributeValue s(String str) {
        return AttributeValue.builder().s(str).build();
    }

    private static AttributeValue d(TemporalAccessor time) {
        return AttributeValue.builder().s(FORMATTER.format(time)).build();
    }

    private static AttributeValue n(Long l) {
        return AttributeValue.builder().n(l.toString()).build();
    }

    private static AttributeValue m(Map<String, AttributeValue> map) {
        return AttributeValue.builder().m(map).build();
    }

    private static Map<String, AttributeValue> metricToItem(JavassistMetric metric) {
        // Partition Key is workload
        AttributeValue key = s(metric.workload());
        // Sort key is timestamp
        AttributeValue sort = d(Instant.now());
        // Input Parameters value
        Map<String, AttributeValue> params = new HashMap<>();
        for (Map.Entry<String, String> val : metric.params().entrySet()) {
            params.put(val.getKey(), s(val.getValue()));
        }
        // Metrics value
        Map<String, AttributeValue> metrics = new HashMap<>();
        for (Map.Entry<String, Long> val : metric.metrics().entrySet()) {
            params.put(val.getKey(), n(val.getValue()));
        }
        // Item
        return Map.of(
                PARTITION_KEY, key,
                SORT_KEY, sort,
                PARAMS, m(params),
                METRICS, m(metrics));
    }
}
