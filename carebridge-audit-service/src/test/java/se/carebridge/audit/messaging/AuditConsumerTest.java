package se.carebridge.audit.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AuditConsumerTest {

    private AuditConsumer consumer;

    private RabbitMqConnectionManager connectionManager;

    private Connection connection;

    private Channel channel;

    @BeforeEach
    void setUp() throws Exception {

        connectionManager =
            mock(RabbitMqConnectionManager.class);

        connection = mock(Connection.class);

        channel = mock(Channel.class);

        when(connectionManager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(channel);

        when(channel.isOpen())
            .thenReturn(true);

        when(channel.basicConsume(
                anyString(),
                anyBoolean(),
                any(DeliverCallback.class),
                any(CancelCallback.class)))
            .thenReturn("audit-test-consumer");

        consumer = new AuditConsumer();

        consumer.connectionManager = connectionManager;

        consumer.messageHandler =
            mock(AuditMessageHandler.class);

        consumer.deliveryPolicy =
            new AuditDeliveryPolicy();

        consumer.retryPolicy =
            new AuditRetryPolicy();

        consumer.enabled = true;

        consumer.queue = "carebridge.audit";

        consumer.prefetch = 10;
    }

    @AfterEach
    void tearDown() {

        consumer.stop();
    }

    @Test
    void shouldInitiallyBeStopped() {

        assertEquals(
            AuditConsumerState.STOPPED,
            consumer.getState()
        );

        assertFalse(consumer.isRunning());

        assertFalse(consumer.isPaused());

        assertEquals(0, consumer.getRetryAttempts());

        verifyNoInteractions(connectionManager);
    }

    @Test
    void shouldNotStartWhenDisabled()
            throws Exception {

        consumer.enabled = false;

        consumer.start();

        assertFalse(consumer.isRunning());

        assertEquals(
            AuditConsumerState.STOPPED,
            consumer.getState()
        );

        verifyNoInteractions(connectionManager);
    }

    @Test
    void shouldRegisterConsumerWithManualAcknowledgement()
            throws Exception {

        consumer.start();

        var order = inOrder(
            connectionManager,
            connection,
            channel
        );

        order.verify(connectionManager)
            .getConnection();

        order.verify(connection)
            .createChannel();

        order.verify(channel)
            .queueDeclarePassive("carebridge.audit");

        order.verify(channel)
            .basicQos(10);

        order.verify(channel)
            .basicConsume(
                eq("carebridge.audit"),
                eq(false),
                any(DeliverCallback.class),
                any(CancelCallback.class)
            );

        assertTrue(consumer.isRunning());

        assertEquals(
            AuditConsumerState.RUNNING,
            consumer.getState()
        );

        System.out.println(
            "Manual acknowledgement registration: VERIFIED"
        );
    }

    @Test
    void shouldNotRegisterConsumerTwice()
            throws Exception {

        consumer.start();

        consumer.start();

        verify(connectionManager, times(1))
            .getConnection();

        verify(connection, times(1))
            .createChannel();

        verify(channel, times(1))
            .basicConsume(
                eq("carebridge.audit"),
                eq(false),
                any(DeliverCallback.class),
                any(CancelCallback.class)
            );

        assertTrue(consumer.isRunning());

        System.out.println(
            "Duplicate consumer registration prevention: VERIFIED"
        );
    }

    @Test
    void shouldRejectInvalidPrefetch()
            throws Exception {

        consumer.prefetch = 0;

        IllegalStateException failure =
            assertThrows(
                IllegalStateException.class,
                consumer::start
            );

        assertEquals(
            "Consumer prefetch must be positive",
            failure.getMessage()
        );

        assertFalse(consumer.isRunning());

        verifyNoInteractions(connectionManager);
    }

    @Test
    void shouldRejectMissingChannel()
            throws Exception {

        when(connection.createChannel())
            .thenReturn(null);

        IOException failure =
            assertThrows(
                IOException.class,
                consumer::start
            );

        assertEquals(
            "Unable to allocate audit channel",
            failure.getMessage()
        );

        assertFalse(consumer.isRunning());

        assertEquals(
            AuditConsumerState.STOPPED,
            consumer.getState()
        );
    }

    @Test
    void shouldCleanUpChannelAfterRegistrationFailure()
            throws Exception {

        when(channel.basicConsume(
                anyString(),
                anyBoolean(),
                any(DeliverCallback.class),
                any(CancelCallback.class)))
            .thenThrow(
                new IOException(
                    "Controlled registration failure"
                )
            );

        doAnswer(invocation -> {

            when(channel.isOpen())
                .thenReturn(false);

            return null;

        }).when(channel).abort();

        assertThrows(
            IOException.class,
            consumer::start
        );

        verify(channel, timeout(5000))
            .abort();

        assertFalse(consumer.isRunning());

        System.out.println(
            "Registration failure channel cleanup: VERIFIED"
        );
    }

    @Test
    void shouldPreventRestartAfterShutdown()
            throws Exception {

        consumer.start();

        consumer.stop();

        assertEquals(
            AuditConsumerState.SHUTDOWN,
            consumer.getState()
        );

        assertFalse(consumer.isRunning());

        consumer.start();

        consumer.maintain();

        consumer.stop();

        verify(connectionManager, times(1))
            .getConnection();

        verify(connection, times(1))
            .createChannel();

        verify(channel, times(1))
            .abort();

        assertFalse(consumer.isRunning());

        System.out.println(
            "Restart prevention after shutdown: VERIFIED"
        );
    }
}
