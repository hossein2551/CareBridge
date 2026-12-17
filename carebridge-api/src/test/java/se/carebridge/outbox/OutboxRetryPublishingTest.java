package se.carebridge.outbox;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import se.carebridge.messaging.RabbitMqPublisher;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@QuarkusTest
class OutboxRetryPublishingTest {

    @Inject
    OutboxPublishingService publishingService;

    @InjectMock
    RabbitMqPublisher publisher;

    @ConfigProperty(
        name = "quarkus.datasource.jdbc.url"
    )
    String databaseUrl;

    private final List<UUID> createdIds =
        new ArrayList<>();

    @BeforeEach
    void setUp() {

        verifyTestDatabase();

        QuarkusTransaction.requiringNew().run(() -> {

            assertEquals(
                0L,
                OutboxEventEntity.count(),
                "Outbox test table must be empty"
            );
        });

        reset(publisher);
    }

    @AfterEach
    void cleanUp() {

        verifyTestDatabase();

        QuarkusTransaction.requiringNew().run(() -> {

            for (UUID id : createdIds) {

                OutboxEventEntity.deleteById(id);
            }
        });

        createdIds.clear();
    }

    @Test
    void shouldPublishEventSuccessfully()
            throws Exception {

        UUID id = createEvent("AppointmentCreated");

        assertEquals(
            OutboxPublishResult.PUBLISHED,
            publishingService.publishNextEventWithRetry()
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

        verify(publisher, times(1)).publish(
            eq(id),
            eq("appointment.created"),
            eq("AppointmentCreated"),
            anyString()
        );
    }

    @Test
    void shouldPersistRetryAfterIOException()
            throws Exception {

        UUID id = createEvent("AppointmentCreated");

        doThrow(new IOException("Broker unavailable"))
            .when(publisher)
            .publish(
                eq(id),
                anyString(),
                anyString(),
                anyString()
            );

        Instant before = Instant.now();

        assertEquals(
            OutboxPublishResult.RETRY_SCHEDULED,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(OutboxStatus.PENDING, saved.status);
        assertEquals(1, saved.retryCount);
        assertNotNull(saved.nextRetryAt);
        assertTrue(saved.nextRetryAt.isAfter(before));
        assertEquals("TRANSIENT: IOException", saved.lastError);
        assertNull(saved.publishedAt);
    }

    @Test
    void shouldPersistRetryAfterTimeout()
            throws Exception {

        UUID id = createEvent("AppointmentCreated");

        doThrow(new TimeoutException("Confirmation timeout"))
            .when(publisher)
            .publish(
                eq(id),
                anyString(),
                anyString(),
                anyString()
            );

        assertEquals(
            OutboxPublishResult.RETRY_SCHEDULED,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(OutboxStatus.PENDING, saved.status);
        assertEquals(1, saved.retryCount);
        assertNotNull(saved.nextRetryAt);
        assertEquals("TRANSIENT: TimeoutException", saved.lastError);
        assertNull(saved.publishedAt);
    }

    @Test
    void shouldNotPublishBeforeNextRetryTime()
            throws Exception {

        UUID id = createEvent("AppointmentCreated");

        QuarkusTransaction.requiringNew().run(() -> {

            OutboxEventEntity event = findEvent(id);

            event.retryCount = 1;

            event.nextRetryAt =
                Instant.now().plusSeconds(3600);
        });

        assertEquals(
            OutboxPublishResult.NO_EVENT,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(OutboxStatus.PENDING, saved.status);
        assertEquals(1, saved.retryCount);
        assertNotNull(saved.nextRetryAt);

        verifyNoInteractions(publisher);
    }

    @Test
    void shouldRecoverAfterTransientFailure()
            throws Exception {

        UUID id = createEvent("AppointmentCreated");

        doThrow(new IOException("Broker unavailable"))
            .doNothing()
            .when(publisher)
            .publish(
                eq(id),
                anyString(),
                anyString(),
                anyString()
            );

        assertEquals(
            OutboxPublishResult.RETRY_SCHEDULED,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity failedAttempt = readEvent(id);

        assertEquals(OutboxStatus.PENDING, failedAttempt.status);
        assertEquals(1, failedAttempt.retryCount);
        assertNotNull(failedAttempt.nextRetryAt);

        makeRetryEligible(id);

        assertEquals(
            OutboxPublishResult.PUBLISHED,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(OutboxStatus.PUBLISHED, saved.status);
        assertEquals(1, saved.retryCount);
        assertNotNull(saved.publishedAt);
        assertNull(saved.nextRetryAt);
        assertNull(saved.lastError);

        verify(publisher, times(2)).publish(
            eq(id),
            eq("appointment.created"),
            eq("AppointmentCreated"),
            anyString()
        );
    }

    @Test
    void shouldMarkUnsupportedEventAsFailed()
            throws Exception {

        UUID id = createEvent("UnsupportedEvent");

        assertEquals(
            OutboxPublishResult.PERMANENT_FAILURE,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(OutboxStatus.FAILED, saved.status);
        assertEquals(1, saved.retryCount);
        assertNull(saved.nextRetryAt);
        assertNull(saved.publishedAt);

        assertEquals(
            "PERMANENT: PermanentOutboxException",
            saved.lastError
        );

        verifyNoInteractions(publisher);
    }

    @Test
    void shouldContinueAfterPermanentFailure()
            throws Exception {

        UUID failedId = createEvent("UnsupportedEvent");

        UUID validId = createEvent("AppointmentCreated");

        QuarkusTransaction.requiringNew().run(() -> {

            findEvent(failedId).createdAt =
                Instant.now().minusSeconds(60);
        });

        assertEquals(
            OutboxPublishResult.PERMANENT_FAILURE,
            publishingService.publishNextEventWithRetry()
        );

        assertEquals(
            OutboxPublishResult.PUBLISHED,
            publishingService.publishNextEventWithRetry()
        );

        assertEquals(
            OutboxStatus.FAILED,
            readEvent(failedId).status
        );

        assertEquals(
            OutboxStatus.PUBLISHED,
            readEvent(validId).status
        );

        verify(publisher, times(1)).publish(
            eq(validId),
            eq("appointment.created"),
            eq("AppointmentCreated"),
            anyString()
        );

        verifyNoMoreInteractions(publisher);
    }

    @Test
    void shouldRollbackUnexpectedFailure()
            throws Exception {

        UUID id = createEvent("AppointmentCreated");

        doThrow(new IllegalStateException("Unexpected failure"))
            .when(publisher)
            .publish(
                eq(id),
                anyString(),
                anyString(),
                anyString()
            );

        assertThrows(
            IllegalStateException.class,
            () -> publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity saved = readEvent(id);

        assertEquals(OutboxStatus.PENDING, saved.status);
        assertEquals(0, saved.retryCount);
        assertNull(saved.nextRetryAt);
        assertNull(saved.lastError);
        assertNull(saved.publishedAt);
    }

    @Test
    void shouldNotRepublishPublishedEvent()
            throws Exception {

        UUID id = createEvent("AppointmentCreated");

        assertEquals(
            OutboxPublishResult.PUBLISHED,
            publishingService.publishNextEventWithRetry()
        );

        assertEquals(
            OutboxPublishResult.NO_EVENT,
            publishingService.publishNextEventWithRetry()
        );

        verify(publisher, times(1)).publish(
            eq(id),
            eq("appointment.created"),
            eq("AppointmentCreated"),
            anyString()
        );

        verifyNoMoreInteractions(publisher);
    }

    @Test
    void shouldReturnNoEventWhenOutboxIsEmpty()
            throws Exception {

        assertEquals(
            OutboxPublishResult.NO_EVENT,
            publishingService.publishNextEventWithRetry()
        );

        verifyNoInteractions(publisher);
    }

    private UUID createEvent(String eventType) {

        UUID id = QuarkusTransaction.requiringNew().call(() -> {

            OutboxEventEntity event =
                new OutboxEventEntity();

            event.aggregateType = "Appointment";
            event.aggregateId = 999400L;
            event.eventType = eventType;
            event.payload = "{\"appointmentId\":999400}";

            event.persistAndFlush();

            return event.id;
        });

        createdIds.add(id);

        return id;
    }

    private void makeRetryEligible(UUID id) {

        QuarkusTransaction.requiringNew().run(() -> {

            findEvent(id).nextRetryAt =
                Instant.now().minusSeconds(1);
        });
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

    private void verifyTestDatabase() {

        assertTrue(
            databaseUrl.matches(
                "^jdbc:postgresql://"
                    + "(127\\.0\\.0\\.1|localhost)"
                    + ":5432/carebridge_test_db$"
            ),
            "Tests must use carebridge_test_db"
        );
    }
}
