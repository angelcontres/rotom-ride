package com.carbook.rides.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * External client settings for Go gRPC (route-matcher-service) and Python REST (contributions-service).
 */
@ConfigurationProperties(prefix = "carbook.clients")
public record ClientProperties(
        RouteMatcherProperties routeMatcher,
        ContributionsProperties contributions
) {
    public record RouteMatcherProperties(
            String host,
            int port,
            long deadlineMs
    ) {
    }

    public record ContributionsProperties(
            String baseUrl,
            int timeoutMs
    ) {
    }
}
