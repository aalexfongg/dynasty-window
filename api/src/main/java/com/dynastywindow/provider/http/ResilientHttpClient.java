package com.dynastywindow.provider.http;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * GETs JSON from one upstream API with timeouts, retries with exponential backoff, and a failure cooldown.
 *
 * <p>Only transient failures are retried: timeouts, connection errors, HTTP 429 and 5xx. A 404 (or Sleeper's
 * {@code null} body for unknown users) is returned as {@code null} so callers can raise a not-found error. After
 * a call fails for good, {@link #coolingDown()} stays true for {@link HttpSettings#failureCooldown()} so callers
 * can serve cached data immediately instead of waiting through retries on every request while the source is down.
 */
public class ResilientHttpClient {

    private static final Logger log = LoggerFactory.getLogger(ResilientHttpClient.class);

    private final String name;
    private final RestClient restClient;
    private final RetryTemplate retryTemplate;
    private final HttpSettings settings;
    private final Clock clock;
    private final AtomicReference<Instant> lastFailure = new AtomicReference<>();

    public ResilientHttpClient(String name, String baseUrl, HttpSettings settings, Clock clock) {
        this.name = name;
        this.settings = settings;
        this.clock = clock;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(settings.connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(settings.readTimeout());
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader("User-Agent", "dynasty-window")
                .defaultHeader("Accept", "application/json")
                .build();
        RetryPolicy policy = RetryPolicy.builder()
                .maxRetries(settings.maxRetries())
                .delay(settings.initialBackoff())
                .multiplier(settings.backoffMultiplier())
                .maxDelay(settings.maxBackoff())
                .predicate(e -> e instanceof UpstreamException u && u.retryable())
                .build();
        this.retryTemplate = new RetryTemplate(policy);
    }

    public String name() {
        return name;
    }

    /**
     * GETs a path relative to the base URL. URI variables are encoded.
     *
     * @return the response body, or null for 404 and empty/{@code null} bodies
     * @throws UpstreamException when the call fails after all retries
     */
    public String get(String uriTemplate, Object... uriVariables) {
        try {
            String body = retryTemplate.execute(() -> attempt(uriTemplate, uriVariables));
            lastFailure.set(null);
            return body == null || body.isBlank() || body.equals("null") ? null : body;
        } catch (RetryException e) {
            lastFailure.set(clock.instant());
            Throwable last = e.getLastException();
            log.warn("{} GET {} failed after {} retries: {}", name, uriTemplate, e.getRetryCount(), last.getMessage());
            if (last instanceof UpstreamException upstream) {
                throw upstream;
            }
            throw new UpstreamException(name + " request failed: " + last.getMessage(), false, last);
        }
    }

    /** True for a while after a call failed for good, so callers can skip straight to cached data. */
    public boolean coolingDown() {
        Instant failedAt = lastFailure.get();
        return failedAt != null && failedAt.plus(settings.failureCooldown()).isAfter(clock.instant());
    }

    private String attempt(String uriTemplate, Object[] uriVariables) {
        try {
            return restClient.get().uri(uriTemplate, uriVariables).retrieve().body(String.class);
        } catch (HttpStatusCodeException e) {
            int status = e.getStatusCode().value();
            if (status == 404) {
                return null;
            }
            boolean retryable = status == 429 || e.getStatusCode().is5xxServerError();
            throw new UpstreamException("%s returned HTTP %d".formatted(name, status), retryable, e);
        } catch (ResourceAccessException e) {
            throw new UpstreamException("%s unreachable: %s".formatted(name, e.getMessage()), true, e);
        } catch (RestClientException e) {
            throw new UpstreamException("%s request failed: %s".formatted(name, e.getMessage()), false, e);
        }
    }
}
