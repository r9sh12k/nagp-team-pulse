package com.teampulse.lambda;

import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.EventBridgeClientBuilder;

import java.net.URI;

/**
 * Factory for AWS SDK clients used by Lambdas. Clients are created once per execution environment
 * (static init) and reused across invocations. Under SnapStart no credentials are resolved during
 * init: the default provider chain resolves them lazily on first use, after restore.
 *
 * <p>{@code AWS_ENDPOINT_URL_DYNAMODB} / {@code AWS_ENDPOINT_URL_EVENTBRIDGE} point the clients at
 * DynamoDB Local or the local router during development and tests.
 */
public final class AwsClients {

    private AwsClients() {
    }

    public static DynamoDbClient dynamoDb(LambdaEnvironment env) {
        DynamoDbClientBuilder builder = DynamoDbClient.builder().httpClientBuilder(UrlConnectionHttpClient.builder());
        String endpoint = env.getOrDefault("AWS_ENDPOINT_URL_DYNAMODB", null);
        if (endpoint != null) {
            builder.endpointOverride(URI.create(endpoint));
        }
        return builder.build();
    }

    public static EventBridgeClient eventBridge(LambdaEnvironment env) {
        EventBridgeClientBuilder builder = EventBridgeClient.builder().httpClientBuilder(UrlConnectionHttpClient.builder());
        String endpoint = env.getOrDefault("AWS_ENDPOINT_URL_EVENTBRIDGE", null);
        if (endpoint != null) {
            builder.endpointOverride(URI.create(endpoint));
        }
        return builder.build();
    }
}
