package se.carebridge.audit.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuditConsumerSchedulerTest {

    private AuditConsumer consumer;
    private AuditConsumerScheduler scheduler;

    @BeforeEach
    void setUp() {

        consumer = mock(AuditConsumer.class);

        scheduler = new AuditConsumerScheduler();

        scheduler.consumer = consumer;
        scheduler.schedulerEnabled = true;
        scheduler.consumerEnabled = true;
    }

    @Test
    void shouldMaintainEnabledConsumer() {

        scheduler.maintainConsumer();

        verify(consumer, times(1)).maintain();
    }

    @Test
    void shouldSkipWhenSchedulerIsDisabled() {

        scheduler.schedulerEnabled = false;

        scheduler.maintainConsumer();

        verifyNoInteractions(consumer);
    }

    @Test
    void shouldSkipWhenConsumerIsDisabled() {

        scheduler.consumerEnabled = false;

        scheduler.maintainConsumer();

        verifyNoInteractions(consumer);
    }

    @Test
    void shouldSkipWhenBothAreDisabled() {

        scheduler.schedulerEnabled = false;
        scheduler.consumerEnabled = false;

        scheduler.maintainConsumer();

        verifyNoInteractions(consumer);
    }

    @Test
    void shouldHandleUnexpectedMaintenanceFailure() {

        doThrow(new IllegalStateException(
            "Controlled maintenance failure"
        )).when(consumer).maintain();

        assertDoesNotThrow(
            scheduler::maintainConsumer
        );

        verify(consumer, times(1)).maintain();
    }

    @Test
    void shouldContinueAfterPreviousMaintenanceFailure() {

        doThrow(new IllegalStateException(
            "Controlled maintenance failure"
        ))
        .doNothing()
        .when(consumer).maintain();

        assertDoesNotThrow(
            scheduler::maintainConsumer
        );

        assertDoesNotThrow(
            scheduler::maintainConsumer
        );

        verify(consumer, times(2)).maintain();
    }
}