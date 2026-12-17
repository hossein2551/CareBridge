
package se.carebridge.outbox;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OutboxPublisherSchedulerTest {

    private OutboxPublishingService publishingService;
    private OutboxPublisherScheduler scheduler;

    @BeforeEach
    void prepare() {

        publishingService =
            mock(OutboxPublishingService.class);

        scheduler = new OutboxPublisherScheduler();

        scheduler.publishingService = publishingService;
        scheduler.enabled = true;
        scheduler.batchSize = 10;
    }

    @Test
    void shouldNotPublishWhenDisabled() {

        scheduler.enabled = false;

        scheduler.publishPendingEvents();

        verifyNoInteractions(publishingService);
    }

    @Test
    void shouldRespectConfiguredBatchSize()
            throws Exception {

        scheduler.batchSize = 3;

        when(publishingService.publishNextEvent())
            .thenReturn(true);

        scheduler.publishPendingEvents();

        verify(publishingService, times(3))
            .publishNextEvent();

        verifyNoMoreInteractions(publishingService);
    }

    @Test
    void shouldStopWhenNoMoreEventsExist()
            throws Exception {

        when(publishingService.publishNextEvent())
            .thenReturn(true, true, false);

        scheduler.publishPendingEvents();

        verify(publishingService, times(3))
            .publishNextEvent();

        verifyNoMoreInteractions(publishingService);
    }

    @Test
    void shouldStopBatchWhenPublicationFails()
            throws Exception {

        when(publishingService.publishNextEvent())
            .thenReturn(true)
            .thenThrow(new IOException(
                "Simulated connection failure"
            ));

        assertDoesNotThrow(
            () -> scheduler.publishPendingEvents()
        );

        verify(publishingService, times(2))
            .publishNextEvent();

        verifyNoMoreInteractions(publishingService);
    }

    @Test
    void shouldHandleConfirmationTimeout()
            throws Exception {

        when(publishingService.publishNextEvent())
            .thenThrow(new TimeoutException(
                "Simulated confirmation timeout"
            ));

        assertDoesNotThrow(
            () -> scheduler.publishPendingEvents()
        );

        verify(publishingService, times(1))
            .publishNextEvent();

        verifyNoMoreInteractions(publishingService);
    }

    @Test
    void shouldRejectInvalidBatchSize() {

        scheduler.batchSize = 0;

        scheduler.publishPendingEvents();

        scheduler.batchSize = -1;

        scheduler.publishPendingEvents();

        verifyNoInteractions(publishingService);
    }

    @Test
    void shouldPreserveThreadInterruptStatus()
            throws Exception {

        when(publishingService.publishNextEvent())
            .thenThrow(new InterruptedException(
                "Simulated interruption"
            ));

        try {

            scheduler.publishPendingEvents();

            assertTrue(
                Thread.currentThread().isInterrupted()
            );

            verify(publishingService, times(1))
                .publishNextEvent();

            verifyNoMoreInteractions(publishingService);

        } finally {

            Thread.interrupted();
        }
    }
}
