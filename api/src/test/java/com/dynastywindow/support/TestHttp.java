package com.dynastywindow.support;

import com.dynastywindow.provider.http.HttpSettings;
import java.time.Duration;

public final class TestHttp {

    /** Short timeouts and backoff so failure-path tests run fast: 3 attempts, 10 ms then 20 ms apart. */
    public static final HttpSettings SETTINGS = new HttpSettings(
            Duration.ofSeconds(1), Duration.ofMillis(500), 2, Duration.ofMillis(10), 2.0, Duration.ofMillis(50),
            Duration.ofMinutes(2));

    private TestHttp() {}
}
