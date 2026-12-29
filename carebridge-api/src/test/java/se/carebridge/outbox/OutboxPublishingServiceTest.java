
package se.carebridge.outbox;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.eclipse.microprofile.config.ConfigProvider;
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
import static org.mockito.ArgumentMatchers.*;

@QuarkusTest
class OutboxPublishingServiceTest {

    @Inject
    OutboxPublishingService publishingService;

    @InjectMock
    RabbitMqPublisher publisher;

    @Inject
    ObjectMapper objectMapper;

    private final List<UUID> createdIds =
        new ArrayList<>();

    private static final String PAYLOAD =
        "{\"appointmentId\":1}";

    @BeforeEach
    void prepare() {

        String databaseUrl = ConfigProvider.getConfig()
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
    void cleanup() {

        if (createdIds.isEmpty()) {
            return;
        }

        QuarkusTransaction.requiringNew().run(() -> {

            for (UUID id : createdIds) {
                OutboxEventEntity.deleteById(id);
            }
        });

        createdIds.clear();
    }

    @Test
    void shouldMarkEventAsPublishedAfterSuccessfulDelivery()
            throws Exception {

        UUID id = createEvent(
            "AppointmentCreated",
            OutboxStatus.PENDING
        );

        assertEquals(
            OutboxPublishResult.PUBLISHED,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity event = findEvent(id);

        assertEquals(
            OutboxStatus.PUBLISHED,
            event.status
        );

        assertNotNull(event.publishedAt);
        assertNull(event.nextRetryAt);
        assertNull(event.lastError);

        verifyPublication(id);

        System.out.println(
            "Successful publication: PUBLISHED"
        );
    }

    @Test
    void shouldKeepEventPendingWhenPublicationFails()
            throws Exception {

        UUID id = createEvent(
            "AppointmentCreated",
            OutboxStatus.PENDING
        );

        doThrow(new IOException(
            "Simulated RabbitMQ connection failure"
        )).when(publisher).publish(
            eq(id),
            anyString(),
            anyString(),
            anyString()
        );

        assertEquals(
            OutboxPublishResult.RETRY_SCHEDULED,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity event = findEvent(id);

        assertEquals(
            OutboxStatus.PENDING,
            event.status
        );

        assertNull(event.publishedAt);
        assertEquals(1, event.retryCount);
        assertNotNull(event.nextRetryAt);
        assertNotNull(event.lastError);

        verifyPublication(id);

        System.out.println(
            "Connection failure: event remains PENDING"
        );
    }

    @Test
    void shouldKeepEventPendingWhenConfirmationTimesOut()
            throws Exception {

        UUID id = createEvent(
            "AppointmentCreated",
            OutboxStatus.PENDING
        );

        doThrow(new TimeoutException(
            "Simulated publisher confirmation timeout"
        )).when(publisher).publish(
            eq(id),
            anyString(),
            anyString(),
            anyString()
        );

        assertEquals(
            OutboxPublishResult.RETRY_SCHEDULED,
            publishingService.publishNextEventWithRetry()
        );

        OutboxEventEntity event = findEvent(id);

        assertEquals(
            OutboxStatus.PENDING,
            event.status
        );

        assertNull(event.publishedAt);
        assertEquals(1, event.retryCount);
        assertNotNull(event.nextRetryAt);
        assertNotNull(event.lastError);

        verifyPublication(id);

        System.out.println(
            "Confirmation timeout: event remains PENDING"
        );
    }

    @Test
    void shouldReturnNoEventWhenNoPendingEventsExist()
            throws Exception {

        assertEquals(
            OutboxPublishResult.NO_EVENT,
            publishingService.publishNextEventWithRetry()
        );

        verifyNoInteractions(publisher);

        System.out.println(
            "Empty outbox: no publication attempted"
        );
    }

    @Test
    void shouldNotPublishAlreadyPublishedEvents()
            throws Exception {

        UUID id = createEvent(
            "AppointmentCreated",
            OutboxStatus.PENDING
        );

        assertEquals(
            OutboxPublishResult.PUBLISHED,
            publishingService.publishNextEventWithRetry()
        );

        assertEquals(
            OutboxPublishResult.NO_EVENT,
            publishingService.publishNextEventWithRetry()
        );

        verifyPublication(id);

        assertEquals(
            OutboxStatus.PUBLISHED,
            findEvent(id).status
        );

        System.out.println(
            "Published event was not sent again"
        );
    }

    @Test
    void shouldRejectUnsupportedEventTypes() throws Exception {

        UUID id = createEvent(
            "UnsupportedEvent",
            OutboxStatus.PENDING
        );

        assertEquals(
            OutboxPublishResult.PERMANENT_FAILURE,
            publishingService.publishNextEventWithRetry()
        );

        verifyNoInteractions(publisher);

        OutboxEventEntity event = findEvent(id);

        assertEquals(
            OutboxStatus.FAILED,
            event.status
        );

        assertNull(event.publishedAt);
        assertEquals(1, event.retryCount);
        assertNull(event.nextRetryAt);

        assertEquals(
            "PERMANENT: PermanentOutboxException",
            event.lastError
        );

        System.out.println(
            "Unsupported event type: marked as FAILED"
        );
    }

    private UUID createEvent(
            String eventType,
            OutboxStatus status) {

        UUID id = QuarkusTransaction.requiringNew()
            .call(() -> {

                OutboxEventEntity event =
                    new OutboxEventEntity();

                event.aggregateType = "Appointment";
                event.aggregateId = 1L;
                event.eventType = eventType;
                event.payload = PAYLOAD;
                event.status = status;

                event.persist();

                return event.id;
            });

        createdIds.add(id);

        return id;
    }

    private OutboxEventEntity findEvent(UUID id) {

        return QuarkusTransaction.requiringNew()
            .call(() -> {

                OutboxEventEntity event =
                    OutboxEventEntity.findById(id);

                assertNotNull(event);

                return event;
            });
    }

    private void verifyPublication(UUID id)
            throws Exception {

        verify(publisher, times(1)).publish(
            eq(id),
            eq("appointment.created"),
            eq("AppointmentCreated"),
            argThat(this::matchesPayload)
        );

        verifyNoMoreInteractions(publisher);
    }

    private boolean matchesPayload(String actualPayload) {

        if (actualPayload == null) {
            return false;
        }

        try {

            return objectMapper.readTree(PAYLOAD)
                .equals(
                    objectMapper.readTree(actualPayload)
                );

        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {

            return false;
        }
    }
}
