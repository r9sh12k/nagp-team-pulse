package com.teampulse.messaging;

import com.teampulse.events.codec.EventCodec;
import com.teampulse.messaging.consume.EventDispatcher;
import com.teampulse.messaging.consume.EventHandler;
import com.teampulse.messaging.consume.ProcessedMessageStore;
import com.teampulse.messaging.consume.SqsEventListener;
import com.teampulse.messaging.outbox.OutboxRelay;
import com.teampulse.messaging.outbox.OutboxWriter;
import com.teampulse.messaging.publish.EventBridgeEventPublisher;
import com.teampulse.messaging.publish.EventPublisher;
import com.teampulse.persistence.tenant.TeamPulseTenantResolver;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.regions.providers.AwsRegionProvider;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.EventBridgeClientBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;

/**
 * Messaging wiring. Producers enable the outbox relay with {@code teampulse.events.outbox.enabled=true};
 * consumers enable SQS consumption by setting {@code teampulse.events.queue}.
 */
@AutoConfiguration(afterName = {
        "com.teampulse.persistence.TeamPulsePersistenceAutoConfiguration",
        "io.awspring.cloud.autoconfigure.core.RegionProviderAutoConfiguration",
        "io.awspring.cloud.autoconfigure.core.CredentialsProviderAutoConfiguration"
})
@EnableConfigurationProperties(MessagingProperties.class)
public class TeamPulseMessagingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    EventCodec eventCodec(JsonMapper jsonMapper) {
        return new EventCodec(jsonMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    Clock systemClock() {
        return Clock.systemUTC();
    }

    /** Producer side: outbox writer, relay and the EventBridge publisher. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "teampulse.events.outbox.enabled", havingValue = "true")
    @EnableScheduling
    static class OutboxConfiguration {

        @Bean
        OutboxWriter outboxWriter(JdbcClient jdbc, EventCodec codec, TeamPulseTenantResolver tenantResolver,
                                  MessagingProperties properties, Clock clock) {
            requireText(properties.source(), "teampulse.events.source");
            requireText(properties.producer(), "teampulse.events.producer");
            return new OutboxWriter(jdbc, codec, tenantResolver, properties, clock);
        }

        @Bean
        OutboxRelay outboxRelay(JdbcClient jdbc, PlatformTransactionManager txManager, EventPublisher publisher,
                                MessagingProperties properties, MeterRegistry meters) {
            return new OutboxRelay(jdbc, new TransactionTemplate(txManager), publisher, properties.outbox(), meters);
        }

        @Bean
        @ConditionalOnMissingBean(EventPublisher.class)
        EventPublisher eventBridgePublisher(ObjectProvider<EventBridgeClient> client,
                                            ObjectProvider<AwsRegionProvider> regions,
                                            ObjectProvider<AwsCredentialsProvider> credentials,
                                            MessagingProperties properties) {
            EventBridgeClient eventBridge = client.getIfAvailable(() -> eventBridgeClient(regions, credentials));
            return new EventBridgeEventPublisher(eventBridge, properties.busName(), properties.source());
        }

        /**
         * Uses Spring Cloud AWS's region and credentials (task role in ECS, static values locally) so the
         * client honours {@code spring.cloud.aws.*}; AWS_ENDPOINT_URL_EVENTBRIDGE still overrides the endpoint.
         */
        private static EventBridgeClient eventBridgeClient(ObjectProvider<AwsRegionProvider> regions,
                                                           ObjectProvider<AwsCredentialsProvider> credentials) {
            EventBridgeClientBuilder builder = EventBridgeClient.builder();
            regions.ifAvailable(r -> builder.region(r.getRegion()));
            credentials.ifAvailable(builder::credentialsProvider);
            return builder.build();
        }

    }

    /** Consumer side: de-duplication store, dispatcher and the SQS listener. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnExpression("'${teampulse.events.queue:}' != ''")
    @EnableScheduling
    static class ConsumerConfiguration {

        @Bean
        ProcessedMessageStore processedMessageStore(JdbcClient jdbc) {
            return new ProcessedMessageStore(jdbc);
        }

        @Bean
        EventDispatcher eventDispatcher(EventCodec codec, ProcessedMessageStore store,
                                        PlatformTransactionManager txManager, MessagingProperties properties,
                                        List<EventHandler<?>> handlers, MeterRegistry meters) {
            requireText(properties.consumerName(), "teampulse.events.consumer-name");
            return new EventDispatcher(codec, store, new TransactionTemplate(txManager), properties.consumerName(),
                    handlers, meters);
        }

        @Bean
        SqsEventListener sqsEventListener(EventDispatcher dispatcher) {
            return new SqsEventListener(dispatcher);
        }
    }

    private static void requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required property " + property);
        }
    }
}
