package com.teampulse.challenge.infrastructure.dynamo;

import com.teampulse.challenge.application.port.ChallengeReadModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** DynamoDB client for {@code tp-challenge} (task-role credentials; DynamoDB Local in development). */
@Configuration(proxyBeanMethods = false)
@Profile("!migrate")
public class DynamoConfig {

    @Bean(destroyMethod = "close")
    DynamoDbClient dynamoDbClient() {
        return DynamoDbClient.create();
    }

    @Bean
    ChallengeReadModel challengeReadModel(DynamoDbClient dynamo,
                                          @Value("${teampulse.dynamodb.challenge-table}") String table) {
        return new DynamoChallengeReadModel(dynamo, table);
    }
}
