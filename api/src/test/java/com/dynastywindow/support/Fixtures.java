package com.dynastywindow.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** Recorded upstream responses under src/test/resources/fixtures (see scripts/record_fixtures.py). */
public final class Fixtures {

    public static final String LEAGUE_ID = "1354612949834035200";
    public static final String USER_ID = "900000000000000001";
    public static final String USERNAME = "manager1";

    private Fixtures() {}

    public static String read(String path) {
        try (InputStream in = Fixtures.class.getResourceAsStream("/fixtures/" + path)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
