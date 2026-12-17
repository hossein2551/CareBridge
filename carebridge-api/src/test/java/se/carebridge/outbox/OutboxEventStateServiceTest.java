package se.carebridge.outbox;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class OutboxEventStateServiceTest {

    @Inject
    OutboxEventStateService stateService;

    @ConfigProperty(
        name = "quarkus.datasource.jdbc.url"
    )
    String databaseUrl;

    private final List<UUID> createdIds =
        new ArrayList<>();

    @BeforeEach
    void verifyTestDatabase() {

        assertTrue(
            databaseUrl.matches(
                "^jdbc:postgresql://"
                    + "(127\\.0\\.0\\.1|localhost)"
                    + ":5432/carebridge_test_db$"
            ),
            "Tests must use carebridge_test_db"
        );
    }

    @AfterEach
    void cleanUp() {

        if (createdIds.isEmpty()) {
            return;
        }

        verifyTestDatabase();

        QuarkusTransaction.requiringNew().run(() -> {

            for (UUID id : createdIds) {

                OutboxEventEntity.deleteById(id);
            }
        });

        createdIds.clear();
    }

    @Test
    void shouldPersistRetryInformation() {

        UUID id = createEvent();

        Instant before = Instant.now();

        QuarkusTransaction.requiringNew().run(() -> {

            stateService.scheduleRetry(
                findEvent(id),
                new IOException("Synthetic broker failure")
            );
        });

        OutboxEventEntity saved = readEvent(id);

        assertEquals(
            OutboxStatus.PENDING,
            saved.status
        );

        assertEquals(1, saved.retryCount);

        assertNotNull(saved.nextRetryAt);

        assertTrue(
            saved.nextRetryAt.isAfter(before)
        );

        assertEquals(
            "TRANSIENT: IOException",
            saved.lastError
        );

        assertNull(saved.publishedAt);
    }

    @Test
    void shouldIncrementRetryCountAcrossTransactions() {

        UUID id = createEvent();

        for (int i = 0; i < 3; i++) {

            QuarkusTransaction.requiringNew().run(() -> {

                stateService.scheduleRetry(
                    findEvent(id),
                    new IOException("Synthetic failure")
                );
            });
        }

        OutboxEventEntity saved = readEvent(id);

        assertEquals(3, saved.retryCount);

        assertEquals(
            OutboxStatus.PENDING,
            saved.status
        );

        assertNotNull(saved.nextRetryAt);
    }

    @Test
    void shouldPersistSuccessfulPublication() {

        UUID id = createEvent();

        QuarkusTransaction.requiringNew().run(() -> {

            stateService.scheduleRetry(
                findEvent(id),
                new IOException("Synthetic failure")
            );
        });

        QuarkusTransaction.requiringNew().run(() -> {

            stateService.markPublished(
                findEvent(id)
            );
        });

        OutboxEventEntity saved = readEvent(id);

        assertEquals(
            OutboxStatus.PUBLISHED,
            saved.status
        );

        assertEquals(1, saved.retryCount);
        assertNotNull(saved.publishedAt);
        assertNull(saved.nextRetryAt);
        assertNull(saved.lastError);
    }

    @Test
    void shouldPersistPermanentFailure() {

        UUID id = createEvent();

        QuarkusTransaction.requiringNew().run(() -> {

            stateService.scheduleRetry(
                findEvent(id),
                new IOException("Synthetic failure")
            );
        });

        QuarkusTransaction.requiringNew().run(() -> {

            stateService.markFailed(
                findEvent(id),
                new PermanentOutboxException(
                    "Unsupported event type"
                )
            );
        });

        OutboxEventEntity saved = readEvent(id);

        assertEquals(
            OutboxStatus.FAILED,
            saved.status
        );

        assertEquals(2, saved.retryCount);

        assertEquals(
            "PERMANENT: PermanentOutboxException",
            saved.lastError
        );

        assertNull(saved.nextRetryAt);
        assertNull(saved.publishedAt);
    }

    @Test
    void shouldPreventRetryCountOverflow() {

        UUID id = createEvent();

        QuarkusTransaction.requiringNew().run(() -> {

            OutboxEventEntity event = findEvent(id);

            event.retryCount = Integer.MAX_VALUE;

            stateService.scheduleRetry(
                event,
                new IOException("Synthetic failure")
            );
        });

        OutboxEventEntity saved = readEvent(id);

        assertEquals(
            Integer.MAX_VALUE,
            saved.retryCount
        );

        assertEquals(
            OutboxStatus.PENDING,
            saved.status
        );

        assertNotNull(saved.nextRetryAt);
    }

    @Test
    void shouldRejectChangesToPublishedEvent() {

        UUID id = createEvent();

        QuarkusTransaction.requiringNew().run(() -> {

            stateService.markPublished(
                findEvent(id)
            );
        });

        assertThrows(
            IllegalStateException.class,
            () -> QuarkusTransaction.requiringNew().run(() -> {

                stateService.scheduleRetry(
                    findEvent(id),
                    new IOException("Synthetic failure")
                );
            })
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(
            OutboxStatus.PUBLISHED,
            saved.status
        );

        assertEquals(0, saved.retryCount);
        assertNotNull(saved.publishedAt);
        assertNull(saved.nextRetryAt);
        assertNull(saved.lastError);
    }

    @Test
    void shouldRejectChangesToFailedEvent() {

        UUID id = createEvent();

        QuarkusTransaction.requiringNew().run(() -> {

            stateService.markFailed(
                findEvent(id),
                new PermanentOutboxException(
                    "Synthetic permanent failure"
                )
            );
        });

        assertThrows(
            IllegalStateException.class,
            () -> QuarkusTransaction.requiringNew().run(() -> {

                stateService.markPublished(
                    findEvent(id)
                );
            })
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(
            OutboxStatus.FAILED,
            saved.status
        );

        assertEquals(1, saved.retryCount);
        assertNull(saved.publishedAt);
        assertNull(saved.nextRetryAt);
    }

    @Test
    void shouldRollbackRetryInformation() {

        UUID id = createEvent();

        assertThrows(
            IllegalStateException.class,
            () -> QuarkusTransaction.requiringNew().run(() -> {

                OutboxEventEntity event = findEvent(id);

                stateService.scheduleRetry(
                    event,
                    new IOException("Synthetic failure")
                );

                event.flush();

                assertEquals(1, event.retryCount);
                assertNotNull(event.nextRetryAt);

                throw new IllegalStateException(
                    "Simulated transaction rollback"
                );
            })
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(
            OutboxStatus.PENDING,
            saved.status
        );

        assertEquals(0, saved.retryCount);
        assertNull(saved.nextRetryAt);
        assertNull(saved.lastError);
        assertNull(saved.publishedAt);
    }

    private UUID createEvent() {

        UUID id = QuarkusTransaction.requiringNew().call(() -> {

            OutboxEventEntity event =
                new OutboxEventEntity();

            event.aggregateType = "Appointment";
            event.aggregateId = 999300L;
            event.eventType = "AppointmentCreated";
            event.payload = "{\"appointmentId\":999300}";

            event.persistAndFlush();

            return event.id;
        });

        createdIds.add(id);

        return id;
    }

    private OutboxEventEntity findEvent(UUID id) {

        OutboxEventEntity event =
            OutboxEventEntity.findById(id);

        assertNotNull(event);

        return event;
    }

    private OutboxEventEntity readEvent(UUID id) {

        return QuarkusTransaction.requiringNew().call(
            () -> findEvent(id)
        );
    }
}
