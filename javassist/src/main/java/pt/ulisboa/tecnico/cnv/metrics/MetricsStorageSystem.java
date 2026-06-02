package pt.ulisboa.tecnico.cnv.metrics;

import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.core.waiters.WaiterResponse;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DescribeTableRequest;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ListTablesRequest;
import software.amazon.awssdk.services.dynamodb.model.ListTablesResponse;
import software.amazon.awssdk.services.dynamodb.model.ProvisionedThroughput;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.dynamodb.waiters.DynamoDbWaiter;

public class MetricsStorageSystem {
    private static String TABLE_NAME = "metrics";
    private static String PARTITION_KEY = "workload";
    private static String SORT_KEY = "timestamp";
    private static DynamoDbClient ddb = DynamoDbClient.builder()
            // This is for running DynamoDB locally
            // .endpointOverride(URI.create("http://localhost:8001"))
            .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
            .build();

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
                // TODO: This was on lab-faas, revisit idk if its adequate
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
