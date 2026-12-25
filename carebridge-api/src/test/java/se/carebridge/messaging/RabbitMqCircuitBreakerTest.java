package se.carebridge.messaging;

import java.io.IOException;
import java.util.UUID;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.InjectMock;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.eclipse.microprofile.faulttolerance.exceptions.CircuitBreakerOpenException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@QuarkusTest
class RabbitMqCircuitBreakerTest {

    @Inject
    RabbitMqPublisher publisher;

    @InjectMock
    RabbitMqConnectionManager connectionManager;

    @Test
    void opensCircuitAndRecoversAutomatically() throws Exception {

        when(connectionManager.getConnection())
            .thenThrow(new IOException("Simulated broker outage"));

        for (int i = 0; i < 3; i++) {
            assertThrows(IOException.class, this::publish);
        }

        verify(connectionManager, times(3)).getConnection();

        assertThrows(
            CircuitBreakerOpenException.class,
            this::publish
        );

        verify(connectionManager, times(3)).getConnection();

        Connection connection = mock(Connection.class);
        Channel channel = mock(Channel.class);

        when(connection.createChannel()).thenReturn(channel);

        doReturn(connection)
            .when(connectionManager).getConnection();

        Thread.sleep(11000);

        assertDoesNotThrow(this::publish);
        assertDoesNotThrow(this::publish);

        verify(connectionManager, times(5)).getConnection();
        verify(channel, times(2)).confirmSelect();
        verify(channel, times(2)).waitForConfirmsOrDie(anyLong());
    }

    private void publish() throws Exception {
        publisher.publish(
            UUID.randomUUID(),
            "appointment.created",
            "AppointmentCreated",
            "{}"
        );
    }
}