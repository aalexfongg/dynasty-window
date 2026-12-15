package com.dynastywindow.serverless;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DatabaseSettingsTest {

    private static final String NEON = "postgresql://dynasty_owner:p%40ss:w0rd@ep-cool-bird-a1b2c3.us-east-1.aws.neon.tech/neondb"
            + "?sslmode=require&channel_binding=require";

    @Test
    void readsNeonsConnectionStringFromTheParameterWhenOneIsNamed() {
        DatabaseSettings db = DatabaseSettings.fromEnvironment(Map.of("DB_URL_PARAMETER", "/dynasty-window/database-url"),
                name -> name.equals("/dynasty-window/database-url") ? NEON : null);

        assertThat(db.url()).isEqualTo("jdbc:postgresql://ep-cool-bird-a1b2c3.us-east-1.aws.neon.tech/neondb"
                + "?sslmode=require&channelBinding=require");
        assertThat(db.username()).isEqualTo("dynasty_owner");
        assertThat(db.password()).isEqualTo("p@ss:w0rd");
        assertThat(db.toString()).doesNotContain("w0rd");
    }

    @Test
    void requiresTlsUnlessTheConnectionStringSaysOtherwise() {
        DatabaseSettings db = DatabaseSettings.fromConnectionString("postgres://u:p@db.example.com:6543/app");

        assertThat(db.url()).isEqualTo("jdbc:postgresql://db.example.com:6543/app?sslmode=require");
    }

    @Test
    void rejectsConnectionStringsWithoutCredentials() {
        assertThatThrownBy(() -> DatabaseSettings.fromConnectionString("postgresql://db.example.com/app"))
                .hasMessageContaining("user name and password");
        assertThatThrownBy(() -> DatabaseSettings.fromConnectionString("mysql://u:p@db.example.com/app"))
                .hasMessageContaining("postgresql://");
    }

    @Test
    void fallsBackToPlainVariablesForLocalRuns() {
        DatabaseSettings db = DatabaseSettings.fromEnvironment(
                Map.of("DB_URL", "jdbc:postgresql://localhost:5432/dynasty", "DB_PASSWORD", "dynasty"), name -> null);

        assertThat(db.username()).isEqualTo("dynasty");
        assertThat(db.password()).isEqualTo("dynasty");
        assertThat(DatabaseSettings.fromParameter(Map.of(), name -> null)).isEmpty();
    }

    @Test
    void failsClearlyWithoutConfiguration() {
        assertThatThrownBy(() -> DatabaseSettings.fromEnvironment(Map.of(), name -> null))
                .hasMessageContaining("DB_URL_PARAMETER");
    }
}
