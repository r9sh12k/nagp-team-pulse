package com.teampulse.bff.routing;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.Map;

/**
 * {@code teampulse.bff.*}.
 *
 * @param services          service name (as in {@link RouteTable}) → base URI via ECS Service Connect
 * @param writesPerMinute   per-user limit for non-GET requests (Backend.md §9.2: 60/min/user)
 * @param publicOrigin      public origin of the SPA, for post-logout redirects
 */
@ConfigurationProperties("teampulse.bff")
public record BffProperties(Map<String, URI> services, int writesPerMinute, String publicOrigin) {

    public BffProperties {
        services = services == null ? Map.of() : Map.copyOf(services);
        writesPerMinute = writesPerMinute <= 0 ? 60 : writesPerMinute;
        for (String service : RouteTable.ROUTES.keySet()) {
            if (!services.containsKey(service)) {
                throw new IllegalStateException("teampulse.bff.services." + service + " is not configured");
            }
        }
    }
}
