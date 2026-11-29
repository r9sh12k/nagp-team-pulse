package com.teampulse.tracking.infrastructure.dynamo;

import com.teampulse.tracking.application.port.StreakReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/**
 * DynamoDB client for {@code tp-streaks}. Region and credentials come from the ECS task role via the
 * default provider chain; {@code AWS_ENDPOINT_URL_DYNAMODB} points at DynamoDB Local in development.
 */
@Configuration(proxyBeanMethods = false)
@Profile("!migrate")
public class DynamoConfig {

    @Bean(destroyMethod = "close")
    DynamoDbClient dynamoDbClient() {
        return DynamoDbClient.create();
    }

    @Bean
    StreakReader streakReader(DynamoDbClient dynamo, @Value("${teampulse.dynamodb.streaks-table}") String table) {
        return new DynamoStreakReader(dynamo, table);
    }
}
