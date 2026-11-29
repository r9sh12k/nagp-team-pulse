package com.teampulse.insight.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code teampulse.insights.*}.
 *
 * @param kThreshold minimum distinct participants for any shared figure (k = 5, configurable per
 *                   environment through Parameter Store; never below 2)
 * @param defaultDays default trend window when {@code from} is omitted
 */
@ConfigurationProperties("teampulse.insights")
public record InsightProperties(int kThreshold, int defaultDays) {

    public InsightProperties {
        kThreshold = kThreshold == 0 ? 5 : kThreshold;
        defaultDays = defaultDays == 0 ? 30 : defaultDays;
        if (kThreshold < 2) {
            throw new IllegalArgumentException("teampulse.insights.k-threshold must be at least 2");
        }
    }
}
