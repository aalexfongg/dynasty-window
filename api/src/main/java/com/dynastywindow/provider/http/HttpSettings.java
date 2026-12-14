package com.dynastywindow.provider.http;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Resilience settings for one upstream API.
 *
 * @param maxRetries retries after the first attempt, so {@code maxRetries + 1} attempts in total
 * @param failureCooldown after a failed call, how long to serve cached data without trying the upstream again
 */
@ConfigurationProperties("providers.http")
public record HttpSettings(
        Duration connectTimeout,
        Duration readTimeout,
        int maxRetries,
        Duration initialBackoff,
        double backoffMultiplier,
        Duration maxBackoff,
        Duration failureCooldown) {

    public HttpSettings withReadTimeout(Duration timeout) {
        return new HttpSettings(connectTimeout, timeout, maxRetries, initialBackoff, backoffMultiplier, maxBackoff, failureCooldown);
    }
}
