package com.teampulse.insight.infrastructure;

import com.teampulse.insight.application.port.TrackingReports;
import com.teampulse.insight.infrastructure.dynamo.DynamoInsightReadModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * Adapters of insight-service: the DynamoDB read model (which is also the node directory for scope
 * checks) and the client-credentials client of event-tracking's reporting endpoint.
 */
@Configuration(proxyBeanMethods = false)
public class InsightInfrastructureConfig {

    @Bean(destroyMethod = "close")
    DynamoDbClient dynamoDbClient() {
        return DynamoDbClient.create();
    }

    @Bean
    DynamoInsightReadModel insightReadModel(DynamoDbClient dynamo, @Value("${teampulse.dynamodb.insights-table}") String table) {
        return new DynamoInsightReadModel(dynamo, table);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    OAuth2AuthorizedClientManager serviceClientManager(ClientRegistrationRepository registrations,
                                                       OAuth2AuthorizedClientService clients) {
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        return manager;
    }

    @Bean
    TrackingReports trackingReports(RestClient.Builder builder, OAuth2AuthorizedClientManager manager,
                                    @Value("${teampulse.event-tracking.base-url}") String baseUrl) {
        OAuth2ClientHttpRequestInterceptor tokens = new OAuth2ClientHttpRequestInterceptor(manager);
        tokens.setClientRegistrationIdResolver(request -> "internal");
        tokens.setPrincipalResolver(request -> new AnonymousAuthenticationToken("insight-service", "insight-service",
                AuthorityUtils.createAuthorityList("ROLE_SERVICE")));
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(10)); // batch report, not on a user's critical path
        RestClient client = builder.baseUrl(baseUrl).requestFactory(requestFactory).requestInterceptor(tokens).build();

        return (orgId, day) -> client.get()
                .uri(uri -> uri.path("/internal/v1/reports/daily-counts").queryParam("date", day).build())
                .header("X-Org-Id", orgId.toString())
                .retrieve()
                .body(new ParameterizedTypeReference<List<TrackingReports.PathCount>>() {
                });
    }
}
