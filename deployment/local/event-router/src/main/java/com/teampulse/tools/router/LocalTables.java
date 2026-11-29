package com.teampulse.tools.router;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.GlobalSecondaryIndex;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.Projection;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.ResourceInUseException;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;

import java.util.ArrayList;
import java.util.List;

/**
 * Creates the three bounded-context tables in DynamoDB Local with the same keys as
 * {@code teampulse-infra/stacks/teampulse} (PK/SK, plus GSI1 on tp-challenge).
 */
public final class LocalTables {

    private static final Logger log = LoggerFactory.getLogger(LocalTables.class);

    private LocalTables() {
    }

    public static void ensure(DynamoDbClient dynamo) {
        create(dynamo, "tp-streaks", false);
        create(dynamo, "tp-challenge", true);
        create(dynamo, "tp-insights", false);
    }

    private static void create(DynamoDbClient dynamo, String name, boolean individualBoardIndex) {
        List<AttributeDefinition> attributes = new ArrayList<>(List.of(
                AttributeDefinition.builder().attributeName("PK").attributeType(ScalarAttributeType.S).build(),
                AttributeDefinition.builder().attributeName("SK").attributeType(ScalarAttributeType.S).build()));
        CreateTableRequest.Builder request = CreateTableRequest.builder()
                .tableName(name)
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .keySchema(key("PK", KeyType.HASH), key("SK", KeyType.RANGE));
        if (individualBoardIndex) {
            attributes.add(AttributeDefinition.builder().attributeName("GSI1PK").attributeType(ScalarAttributeType.S).build());
            attributes.add(AttributeDefinition.builder().attributeName("GSI1SK").attributeType(ScalarAttributeType.N).build());
            request.globalSecondaryIndexes(GlobalSecondaryIndex.builder()
                    .indexName("GSI1")
                    .keySchema(key("GSI1PK", KeyType.HASH), key("GSI1SK", KeyType.RANGE))
                    .projection(Projection.builder().projectionType(ProjectionType.INCLUDE)
                            .nonKeyAttributes("alias", "points").build())
                    .build());
        }
        try {
            dynamo.createTable(request.attributeDefinitions(attributes).build());
            log.info("Created DynamoDB Local table {}", name);
        } catch (ResourceInUseException exists) {
            log.debug("Table {} already exists", name);
        }
    }

    private static KeySchemaElement key(String name, KeyType type) {
        return KeySchemaElement.builder().attributeName(name).keyType(type).build();
    }
}
