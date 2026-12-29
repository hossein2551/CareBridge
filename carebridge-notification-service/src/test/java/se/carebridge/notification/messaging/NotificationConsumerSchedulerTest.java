package se.carebridge.notification.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationConsumerSchedulerTest {

    private NotificationConsumer consumer;
    private NotificationConsumerScheduler scheduler;

    @BeforeEach
    void setUp() {

        consumer = mock(NotificationConsumer.class);

        scheduler = new NotificationConsumerScheduler();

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