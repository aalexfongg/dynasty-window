package com.dynastywindow.provider.sleeper;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param playersReadTimeout the player catalog is ~5 MB, so it gets a longer read timeout than other calls
 * @param playersTtl how often the player catalog is refreshed; Sleeper asks for at most once a day
 * @param rosterTtl rosters and traded picks change the most, so they're cached the shortest
 * @param historyTtl trades from a completed season never change, so they're cached the longest
 */
@ConfigurationProperties("providers.sleeper")
public record SleeperProperties(
        String baseUrl,
        Duration playersReadTimeout,
        Duration playersTtl,
        Duration userTtl,
        Duration leagueTtl,
        Duration rosterTtl,
        Duration historyTtl) {

    public SleeperProperties {
        if (historyTtl == null) {
            historyTtl = Duration.ofDays(7);
        }
    }
}
