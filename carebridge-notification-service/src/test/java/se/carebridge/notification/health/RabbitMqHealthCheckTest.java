package se.carebridge.notification.health;

import se.carebridge.notification.messaging.RabbitMqConnectionManager;

import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RabbitMqHealthCheckTest {

    private RabbitMqHealthCheck healthCheck;
    private RabbitMqConnectionManager manager;

    @BeforeEach
    void setUp() {
        manager = mock(RabbitMqConnectionManager.class);
        healthCheck = new RabbitMqHealthCheck();
        healthCheck.connectionManager = manager;
        healthCheck.enabled = true;
    }

    @Test
    void shouldReportUpWhenConnected() {
        when(manager.isConnected()).thenReturn(true);

        var response = healthCheck.call();

        assertEquals(HealthCheckResponse.Status.UP,
            response.getStatus());

        assertEquals(true,
            response.getData().orElseThrow().get("connected"));
    }

    @Test
    void shouldReportDownWhenDisconnected() {
        when(manager.isConnected()).thenReturn(false);

        var response = healthCheck.call();

        assertEquals(HealthCheckResponse.Status.DOWN,
            response.getStatus());

        assertEquals(false,
            response.getData().orElseThrow().get("connected"));
    }

    @Test
    void shouldReportUpWhenDisabled() {
        healthCheck.enabled = false;

        var response = healthCheck.call();

        assertEquals(HealthCheckResponse.Status.UP,
            response.getStatus());

        assertEquals(false,
            response.getData().orElseThrow().get("enabled"));

        verifyNoInteractions(manager);
    }

    @Test
    void shouldNotCreateConnectionsDuringHealthChecks()
            throws Exception {

        healthCheck.call();
        healthCheck.call();

        verify(manager, times(2)).isConnected();
        verify(manager, never()).getConnection();
        verifyNoMoreInteractions(manager);
    }
}
