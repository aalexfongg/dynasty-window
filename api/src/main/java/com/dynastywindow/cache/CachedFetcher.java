package com.dynastywindow.cache;

import com.dynastywindow.domain.Cached;
import com.dynastywindow.provider.NotFoundException;
import com.dynastywindow.provider.UpstreamUnavailableException;
import com.dynastywindow.provider.http.ResilientHttpClient;
import com.dynastywindow.provider.http.UpstreamException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Read-through cache for upstream GETs with stale fallback.
 *
 * <ol>
 *   <li>A cached copy younger than the TTL is returned without calling the upstream.
 *   <li>Otherwise the upstream is called (with the client's retries). Success replaces the cached copy.
 *   <li>If the upstream fails, or failed moments ago and is cooling down, the last cached copy is returned and
 *       marked stale. With no cached copy, {@link UpstreamUnavailableException} is thrown.
 * </ol>
 */
public class CachedFetcher {

    private static final Logger log = LoggerFactory.getLogger(CachedFetcher.class);

    private final ResilientHttpClient client;
    private final ResponseCache cache;
    private final Clock clock;

    public CachedFetcher(ResilientHttpClient client, ResponseCache cache, Clock clock) {
        this.client = client;
        this.cache = cache;
        this.clock = clock;
    }

    /**
     * @param key cache key, unique per request
     * @param notFound message for {@link NotFoundException} when the upstream says the resource doesn't exist
     * @return the raw JSON body
     */
    public Cached<String> fetch(String key, Duration ttl, String notFound, String uriTemplate, Object... uriVariables) {
        Instant now = clock.instant();
        Optional<ResponseCache.Entry> cached = cache.get(key);
        if (cached.isPresent() && cached.get().fetchedAt().plus(ttl).isAfter(now)) {
            return Cached.fresh(cached.get().body(), cached.get().fetchedAt());
        }
        if (cached.isPresent() && client.coolingDown()) {
            return new Cached<>(cached.get().body(), cached.get().fetchedAt(), true);
        }
        try {
            String body = client.get(uriTemplate, uriVariables);
            if (body == null) {
                throw new NotFoundException(notFound);
            }
            cache.put(key, body, now);
            return Cached.fresh(body, now);
        } catch (UpstreamException e) {
            if (cached.isPresent()) {
                log.warn("Serving stale {} for {} (fetched {}): {}", client.name(), key, cached.get().fetchedAt(), e.getMessage());
                return new Cached<>(cached.get().body(), cached.get().fetchedAt(), true);
            }
            throw new UpstreamUnavailableException(client.name(), client.name() + " is unavailable and nothing is cached", e);
        }
    }
}
