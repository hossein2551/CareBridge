package se.carebridge.audit.messaging;

import com.rabbitmq.client.AMQP;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import jakarta.persistence.PersistenceException;

import se.carebridge.audit.event.AuditEventParser;
import se.carebridge.audit.event.AuditEventProcessingService;
import se.carebridge.audit.event.AuditProcessingResult;
import se.carebridge.audit.event.AuditEventConflictException;
import se.carebridge.audit.event.InvalidEventException;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuditMessageHandlerTest {

    private AuditMessageHandler handler;

    private AuditEventParser parser;

    private AuditEventProcessingService processingService;

    private AuditEventParser.ParsedEvent event;

    private AMQP.BasicProperties properties;

    private byte[] body;

    private static final String ROUTING_KEY =
        "appointment.created";

    @BeforeEach
    void setUp() {

        parser = mock(AuditEventParser.class);

        processingService =
            mock(AuditEventProcessingService.class);

        handler = new AuditMessageHandler();

        handler.parser = parser;

        handler.processingService = processingService;

        UUID eventId = UUID.randomUUID();

        event = new AuditEventParser.ParsedEvent(
            eventId,
            "AppointmentCreated",
            "Appointment",
            1001L,
            ROUTING_KEY,
            "carebridge-api",
            2001L
        );

        properties = new AMQP.BasicProperties.Builder()
            .messageId(eventId.toString())
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .deliveryMode(2)
            .build();

        body = """
            {
                "appointmentId": 1001,
                "healthcareUnitId": 2001,
                "appointmentTime": "2027-01-15T10:00:00",
                "status": "SCHEDULED"
            }
            """.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void shouldReturnCreatedForNewEvent() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenReturn(event);

        when(processingService.process(event))
            .thenReturn(AuditProcessingResult.CREATED);

        assertEquals(
            AuditMessageHandler.Outcome.CREATED,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        verify(processingService).process(event);
    }

    @Test
    void shouldReturnDuplicateForExistingEvent() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenReturn(event);

        when(processingService.process(event))
            .thenReturn(AuditProcessingResult.DUPLICATE);

        assertEquals(
            AuditMessageHandler.Outcome.DUPLICATE,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        verify(processingService).process(event);
    }

    @Test
    void shouldRejectInvalidEventPermanently() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenThrow(
            new InvalidEventException(
                "Invalid event"
            )
        );

        assertEquals(
            AuditMessageHandler.Outcome.PERMANENT_FAILURE,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        verifyNoInteractions(processingService);
    }

    @Test
    void shouldRejectConflictingEventPermanently() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenReturn(event);

        when(processingService.process(event))
            .thenThrow(
                new AuditEventConflictException(
                    "Conflicting event"
                )
            );

        assertEquals(
            AuditMessageHandler.Outcome.PERMANENT_FAILURE,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        verify(processingService).process(event);
    }

    @Test
    void shouldRequireRetryAfterDatabaseFailure() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenReturn(event);

        when(processingService.process(event))
            .thenThrow(
                new PersistenceException(
                    "Controlled database failure"
                )
            );

        assertEquals(
            AuditMessageHandler.Outcome.RETRY_REQUIRED,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        verify(processingService).process(event);
    }

    @Test
    void shouldRequireRetryAfterUnexpectedParserFailure() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenThrow(
            new IllegalStateException(
                "Controlled parser failure"
            )
        );

        assertEquals(
            AuditMessageHandler.Outcome.RETRY_REQUIRED,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        verifyNoInteractions(processingService);
    }

    @Test
    void shouldRequireRetryWhenProcessingReturnsNull() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenReturn(event);

        when(processingService.process(event))
            .thenReturn(null);

        assertEquals(
            AuditMessageHandler.Outcome.RETRY_REQUIRED,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        verify(processingService).process(event);
    }

    @Test
    void shouldForwardMessageAndProcessParsedEventInOrder() {

        when(parser.parse(
            ROUTING_KEY, properties, body
        )).thenReturn(event);

        when(processingService.process(event))
            .thenReturn(AuditProcessingResult.CREATED);

        assertEquals(
            AuditMessageHandler.Outcome.CREATED,
            handler.handle(
                ROUTING_KEY, properties, body
            )
        );

        var order = inOrder(
            parser,
            processingService
        );

        order.verify(parser).parse(
            eq(ROUTING_KEY),
            same(properties),
            same(body)
        );

        order.verify(processingService)
            .process(same(event));

        verifyNoMoreInteractions(
            parser,
            processingService
        );

        System.out.println(
            "Audit message forwarding order: VERIFIED"
        );
    }
}
