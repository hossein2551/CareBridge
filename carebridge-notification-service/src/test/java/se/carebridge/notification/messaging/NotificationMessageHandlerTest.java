package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import se.carebridge.notification.EventConflictException;
import se.carebridge.notification.NotificationProcessingResult;
import se.carebridge.notification.NotificationProcessingService;
import se.carebridge.notification.event.AppointmentCreatedEvent;
import se.carebridge.notification.event.AppointmentEventParser;
import se.carebridge.notification.event.AppointmentEventParser.ParsedEvent;
import se.carebridge.notification.event.InvalidEventException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static se.carebridge.notification.messaging.NotificationMessageHandler.Outcome.*;

class NotificationMessageHandlerTest {

    private NotificationMessageHandler handler;
    private AppointmentEventParser parser;
    private NotificationProcessingService processingService;

    private AMQP.BasicProperties properties;
    private byte[] body;
    private ParsedEvent parsedEvent;

    @BeforeEach
    void setup() {

        parser = mock(AppointmentEventParser.class);

        processingService =
            mock(NotificationProcessingService.class);

        handler = new NotificationMessageHandler();
        handler.parser = parser;
        handler.processingService = processingService;

        UUID eventId = UUID.randomUUID();

        properties = new AMQP.BasicProperties.Builder()
            .messageId(eventId.toString())
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .deliveryMode(2)
            .build();

        body = """
            {
                "appointmentId": 999001,
                "healthcareUnitId": 999002,
                "appointmentTime": "2030-01-15T10:00:00",
                "status": "SCHEDULED"
            }
            """.getBytes(StandardCharsets.UTF_8);

        parsedEvent = new ParsedEvent(
            eventId,
            new AppointmentCreatedEvent(
                999001L,
                999002L,
                LocalDateTime.of(2030, 1, 15, 10, 0),
                "SCHEDULED"
            )
        );
    }

    @Test
    void shouldReturnCreatedForNewEvent() {

        when(parser.parse(properties, body))
            .thenReturn(parsedEvent);

        when(processingService.process(parsedEvent))
            .thenReturn(NotificationProcessingResult.CREATED);

        assertEquals(
            CREATED,
            handler.handle(
                "appointment.created", properties, body
            )
        );

        var order = inOrder(parser, processingService);

        order.verify(parser).parse(properties, body);
        order.verify(processingService).process(parsedEvent);
        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldReturnDuplicateForProcessedEvent() {

        when(parser.parse(properties, body))
            .thenReturn(parsedEvent);

        when(processingService.process(parsedEvent))
            .thenReturn(NotificationProcessingResult.DUPLICATE);

        assertEquals(
            DUPLICATE,
            handler.handle(
                "appointment.created", properties, body
            )
        );

        verify(processingService).process(parsedEvent);
    }

    @Test
    void shouldRejectUnsupportedRoutingKey() {

        assertEquals(
            PERMANENT_FAILURE,
            handler.handle(
                "appointment.cancelled", properties, body
            )
        );

        verifyNoInteractions(parser, processingService);
    }

    @Test
    void shouldRejectMissingRoutingKey() {

        assertEquals(
            PERMANENT_FAILURE,
            handler.handle(null, properties, body)
        );

        verifyNoInteractions(parser, processingService);
    }

    @Test
    void shouldRejectInvalidEvent() {

        when(parser.parse(properties, body))
            .thenThrow(
                new InvalidEventException("Invalid event JSON")
            );

        assertEquals(
            PERMANENT_FAILURE,
            handler.handle(
                "appointment.created", properties, body
            )
        );

        verifyNoInteractions(processingService);
    }

    @Test
    void shouldRejectConflictingEvent() {

        when(parser.parse(properties, body))
            .thenReturn(parsedEvent);

        when(processingService.process(parsedEvent))
            .thenThrow(
                new EventConflictException("Event conflict")
            );

        assertEquals(
            PERMANENT_FAILURE,
            handler.handle(
                "appointment.created", properties, body
            )
        );

        verify(processingService).process(parsedEvent);
    }

    @Test
    void shouldRequireRetryAfterDatabaseFailure() {

        when(parser.parse(properties, body))
            .thenReturn(parsedEvent);

        when(processingService.process(parsedEvent))
            .thenThrow(
                new jakarta.persistence.PersistenceException(
                    "Simulated database outage"
                )
            );

        assertEquals(
            RETRY_REQUIRED,
            handler.handle(
                "appointment.created", properties, body
            )
        );

        verify(processingService).process(parsedEvent);
    }

    @Test
    void shouldRequireRetryAfterUnexpectedFailure() {

        when(parser.parse(properties, body))
            .thenThrow(
                new IllegalStateException(
                    "Simulated unexpected failure"
                )
            );

        assertEquals(
            RETRY_REQUIRED,
            handler.handle(
                "appointment.created", properties, body
            )
        );

        verifyNoInteractions(processingService);
    }
}
