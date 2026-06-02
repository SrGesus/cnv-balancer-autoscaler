package pt.ulisboa.tecnico.cnv.metrics;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.core.waiters.WaiterResponse;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ListTablesRequest;
import software.amazon.awssdk.services.dynamodb.model.ListTablesResponse;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughput;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.waiters.DynamoDbWaiter;

public class MetricsStorageSystem {
    public static final String TABLE_NAME = "metrics";
    public static final String PARTITION_KEY = "workload";
    public static final String SORT_KEY = "timestamp";
    public static final String PARAMS = "params";
    public static final String METRICS = "metrics";
    public static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSSSS'Z'")
            .withZone(ZoneOffset.UTC);

    private static DynamoDbClient ddb = DynamoDbClient.builder()
            // This is for running DynamoDB locally
            // .endpointOverride(URI.create("http://localhost:8001"))
            .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
            .build();

    private static AttributeValue s(String str) {
        return AttributeValue.builder().s(str).build();
    }

    private static AttributeValue n(Long l) {
        return AttributeValue.builder().n(l.toString()).build();
    }

    private static AttributeValue m(Map<String, AttributeValue> map) {
        return AttributeValue.builder().m(map).build();
    }

    public static Map<String, AttributeValue> metricToItem(Metric metric) {
        // Partition Key is workload
        AttributeValue key = s(metric.workload());
        // Sort key is timestamp
        AttributeValue sort = s(MetricsStorageSystem.FORMATTER.format(Instant.now()));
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
        Map<String, AttributeValue> item = Map.of(
                MetricsStorageSystem.PARTITION_KEY, key,
                MetricsStorageSystem.SORT_KEY, sort,
                MetricsStorageSystem.PARAMS, m(params),
                MetricsStorageSystem.METRICS, m(metrics));
        item.put(MetricsStorageSystem.PARTITION_KEY, key);
        return item;
    }

    public static void putMetric(Metric metric) {
        PutItemRequest request = PutItemRequest.builder()
                .tableName(TABLE_NAME)
                .item(metricToItem(metric))
                .build();

        // Put the item into the table
        try {
            ddb.putItem(request);
        } catch (DynamoDbException e) {
            System.err.println("Error putting metric: " + e.getMessage());
        }
    }

    public static void createTableIfNotExists() throws DynamoDbException {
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
        } catch (DynamoDbException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } finally {
            dbWaiter.close();
        }
    }
}
