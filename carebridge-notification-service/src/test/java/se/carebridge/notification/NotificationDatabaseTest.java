package se.carebridge.notification;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationDatabaseTest {

    @Inject
    EntityManager entityManager;

    @Inject
    NotificationRepository repository;

    @BeforeEach
    void verifyDatabaseIsolation() {
        Object[] identity = (Object[]) entityManager
                .createNativeQuery(
                    "SELECT current_database(), current_user"
                )
                .getSingleResult();

        assertEquals(
            "carebridge_notification_test_db",
            identity[0],
            "Tests must use the notification test database"
        );

        assertEquals(
            "carebridge_notification_user",
            identity[1],
            "Unexpected database user"
        );
    }

    @Test
    void shouldConnectToCorrectTestDatabase() {
        assertNotNull(entityManager);
        assertNotNull(repository);
    }

    @Test
    void shouldApplyFlywayMigration() {
        Number count = (Number) entityManager
                .createNativeQuery("""
                    SELECT COUNT(*)
                    FROM flyway_schema_history
                    WHERE version = '1'
                    AND success = true
                    """)
                .getSingleResult();

        assertEquals(1L, count.longValue());
    }

    @Test
    void shouldCreateNotificationsTable() {
        Number count = (Number) entityManager
                .createNativeQuery("""
                    SELECT COUNT(*)
                    FROM information_schema.tables
                    WHERE table_schema = 'public'
                    AND table_name = 'notifications'
                    """)
                .getSingleResult();

        assertEquals(1L, count.longValue());
    }

    @Test
    void shouldMapAllNotificationColumns() {
        Number count = (Number) entityManager
                .createNativeQuery("""
                    SELECT COUNT(*)
                    FROM information_schema.columns
                    WHERE table_schema = 'public'
                    AND table_name = 'notifications'
                    """)
                .getSingleResult();

        assertEquals(10L, count.longValue());
    }

    @Test
    void shouldReadEmptyNotificationTable() {
        assertEquals(0L, repository.count());
    }
}
