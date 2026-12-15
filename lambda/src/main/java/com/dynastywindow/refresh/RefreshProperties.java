package com.dynastywindow.refresh;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Which FantasyCalc formats the daily job refreshes.
 *
 * @param defaultFormats always refreshed, so the most common leagues load instantly the first time (format keys
 *     such as {@code dynasty-qb2-t12-ppr1}; override with {@code REFRESH_DEFAULT_FORMATS})
 * @param activeWindow any other format someone loaded within this window is refreshed too; formats nobody has
 *     looked at for longer are left alone, and the API fetches them on demand if they come back
 */
@ConfigurationProperties("refresh")
public record RefreshProperties(List<String> defaultFormats, Duration activeWindow) {

    public RefreshProperties {
        defaultFormats = defaultFormats == null
                ? List.of("dynasty-qb2-t12-ppr1", "dynasty-qb1-t12-ppr1")
                : List.copyOf(defaultFormats);
        activeWindow = activeWindow == null ? Duration.ofDays(30) : activeWindow;
    }
}
