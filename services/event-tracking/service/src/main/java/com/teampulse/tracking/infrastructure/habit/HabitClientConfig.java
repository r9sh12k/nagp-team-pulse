package com.teampulse.tracking.infrastructure.habit;

import com.teampulse.tracking.application.port.HabitLookup;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.circuitbreaker.CircuitBreakerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.client.OAuth2ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Wires the internal habit client: client-credentials token ({@code internal:habit.read}) from
 * identity-service, connect timeout 500 ms and read timeout 2 s (Backend.md §9.2), wrapped by the
 * circuit breaker in {@link ResilientHabitLookup}. Calls go through ECS Service Connect (ADR-010).
 */
@Configuration(proxyBeanMethods = false)
@Profile("!migrate")
public class HabitClientConfig {

    /** Registration id of the client-credentials client in {@code spring.security.oauth2.client}. */
    static final String REGISTRATION_ID = "internal";

    /** Service tokens are shared by all requests: they are not tied to the end user. */
    private static final Authentication SERVICE_PRINCIPAL = new AnonymousAuthenticationToken(
            "event-tracking-service", "event-tracking-service", AuthorityUtils.createAuthorityList("ROLE_SERVICE"));

    @Bean
    OAuth2AuthorizedClientManager serviceClientManager(ClientRegistrationRepository registrations,
                                                       OAuth2AuthorizedClientService clients) {
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        return manager;
    }

    @Bean
    HabitClient habitClient(RestClient.Builder builder, OAuth2AuthorizedClientManager manager,
                            @Value("${teampulse.habit-service.base-url}") String baseUrl) {
        OAuth2ClientHttpRequestInterceptor tokens = new OAuth2ClientHttpRequestInterceptor(manager);
        tokens.setClientRegistrationIdResolver(request -> REGISTRATION_ID);
        tokens.setPrincipalResolver(request -> SERVICE_PRINCIPAL);

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(2));

        RestClient restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).requestInterceptor(tokens).build();
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(HabitClient.class);
    }

    @Bean
    HabitLookup habitLookup(HabitClient client, CircuitBreakerFactory<?, ?> circuitBreakers) {
        return new ResilientHabitLookup(client, circuitBreakers);
    }
}
