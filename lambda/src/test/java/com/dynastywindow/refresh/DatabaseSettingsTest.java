package com.dynastywindow.refresh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DatabaseSettingsTest {

    private static final String RDS_SECRET = """
            {"engine":"postgres","host":"db.abc.us-east-1.rds.amazonaws.com","port":5432,"dbname":"dynasty",
             "username":"dynasty_admin","password":"s3cret"}""";

    @Test
    void readsTheRdsGeneratedSecretWhenAnArnIsSet() {
        DatabaseSettings db = DatabaseSettings.fromEnvironment(Map.of("DB_SECRET_ARN", "arn:secret"),
                arn -> arn.equals("arn:secret") ? RDS_SECRET : null);

        assertThat(db.url()).isEqualTo("jdbc:postgresql://db.abc.us-east-1.rds.amazonaws.com:5432/dynasty?sslmode=require");
        assertThat(db.username()).isEqualTo("dynasty_admin");
        assertThat(db.password()).isEqualTo("s3cret");
        assertThat(db.toString()).doesNotContain("s3cret");
    }

    @Test
    void fallsBackToPlainVariablesForLocalRuns() {
        DatabaseSettings db = DatabaseSettings.fromEnvironment(
                Map.of("DB_URL", "jdbc:postgresql://localhost:5432/dynasty", "DB_PASSWORD", "dynasty"), arn -> null);

        assertThat(db.username()).isEqualTo("dynasty");
        assertThat(db.password()).isEqualTo("dynasty");
    }

    @Test
    void failsClearlyWithoutConfiguration() {
        assertThatThrownBy(() -> DatabaseSettings.fromEnvironment(Map.of(), arn -> null))
                .hasMessageContaining("DB_SECRET_ARN");
    }
}
