package se.carebridge.outbox;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.TestTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.TransactionalException;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class OutboxRepositoryTest {

    @Inject
    OutboxRepository repository;

    @Inject
    EntityManager entityManager;

    @Test
    @TestTransaction
    void shouldReturnOnlyPendingEvents() {

        clearEvents();

        OutboxEventEntity pending = createEvent(
            OutboxStatus.PENDING,
            Instant.now(),
            null
        );

        createEvent(
            OutboxStatus.PUBLISHED,
            Instant.now(),
            null
        );

        createEvent(
            OutboxStatus.FAILED,
            Instant.now(),
            null
        );

        List<OutboxEventEntity> events =
            repository.findPendingEventsForUpdate(10);

        assertEquals(1, events.size());
        assertEquals(pending.id, events.get(0).id);
    }

    @Test
    @TestTransaction
    void shouldIgnoreEventsWithFutureRetryTime() {

        clearEvents();

        Instant now = Instant.now();

        OutboxEventEntity ready = createEvent(
            OutboxStatus.PENDING,
            now,
            now.minusSeconds(60)
        );

        createEvent(
            OutboxStatus.PENDING,
            now,
            now.plusSeconds(3600)
        );

        List<OutboxEventEntity> events =
            repository.findPendingEventsForUpdate(10);

        assertEquals(1, events.size());
        assertEquals(ready.id, events.get(0).id);
    }

    @Test
    @TestTransaction
    void shouldReturnOldestEventsFirst() {

        clearEvents();

        Instant now = Instant.now();

        OutboxEventEntity newest = createEvent(
            OutboxStatus.PENDING,
            now,
            null
        );

        OutboxEventEntity oldest = createEvent(
            OutboxStatus.PENDING,
            now.minusSeconds(120),
            null
        );

        OutboxEventEntity middle = createEvent(
            OutboxStatus.PENDING,
            now.minusSeconds(60),
            null
        );

        List<UUID> actualIds =
            repository.findPendingEventsForUpdate(10)
                .stream()
                .map(event -> event.id)
                .toList();

        assertEquals(
            List.of(oldest.id, middle.id, newest.id),
            actualIds
        );
    }

    @Test
    @TestTransaction
    void shouldRespectBatchSize() {

        clearEvents();

        for (int i = 0; i < 5; i++) {
            createEvent(
                OutboxStatus.PENDING,
                Instant.now().plusSeconds(i),
                null
            );
        }

        List<OutboxEventEntity> events =
            repository.findPendingEventsForUpdate(2);

        assertEquals(2, events.size());
    }

    @Test
    @TestTransaction
    void shouldRejectInvalidBatchSize() {

        assertThrows(
            IllegalArgumentException.class,
            () -> repository.findPendingEventsForUpdate(0)
        );

        assertThrows(
            IllegalArgumentException.class,
            () -> repository.findPendingEventsForUpdate(-1)
        );
    }

    @Test
    void shouldRequireActiveTransaction() {

        assertThrows(
            TransactionalException.class,
            () -> repository.findPendingEventsForUpdate(10)
        );
    }

    private OutboxEventEntity createEvent(
            OutboxStatus status,
            Instant createdAt,
            Instant nextRetryAt) {

        OutboxEventEntity event =
            new OutboxEventEntity();

        event.aggregateType = "Appointment";
        event.aggregateId = 1L;
        event.eventType = "AppointmentCreated";
        event.payload = "{\"appointmentId\":1}";
        event.status = status;
        event.createdAt = createdAt;
        event.nextRetryAt = nextRetryAt;

        if (status == OutboxStatus.PUBLISHED) {
            event.publishedAt = Instant.now();
        }

        event.persist();

        entityManager.flush();

        return event;
    }

    private void clearEvents() {

        String databaseUrl = org.eclipse.microprofile.config
            .ConfigProvider.getConfig()
            .getValue(
                "quarkus.datasource.jdbc.url",
                String.class
            );

        if (!databaseUrl.matches(
                "^jdbc:postgresql://(127\\.0\\.0\\.1|localhost):5432/carebridge_test_db$")) {

            throw new IllegalStateException(
                "Tests must use the CareBridge test database"
            );
        }

        OutboxEventEntity.deleteAll();
        entityManager.flush();
        entityManager.clear();
    }
}