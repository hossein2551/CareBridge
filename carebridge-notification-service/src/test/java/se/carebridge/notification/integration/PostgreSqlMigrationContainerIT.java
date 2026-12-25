package se.carebridge.notification.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class PostgreSqlMigrationContainerIT {

    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:18.4")
                    .withDatabaseName("carebridge_container_test")
                    .withUsername("carebridge_test")
                    .withPassword("container_test_password");

    @Test
    void shouldApplyAllMigrationsToFreshDatabase() throws Exception {

        Flyway flyway = Flyway.configure()
                .dataSource(
                        postgres.getJdbcUrl(),
                        postgres.getUsername(),
                        postgres.getPassword()
                )
                .locations("classpath:db/migration")
                .load();

        var result = flyway.migrate();

        assertTrue(result.migrationsExecuted > 0);

        flyway.validate();

        assertEquals(0, flyway.info().pending().length);

        try (var connection = DriverManager.getConnection(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword());
             var statement = connection.prepareStatement(
                     "SELECT to_regclass(?)")) {

            statement.setString(1, "public.notifications");

            try (var rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertNotNull(rows.getString(1), "Missing table: notifications");
            }
        }

        assertEquals(0, flyway.migrate().migrationsExecuted);
    }
}
