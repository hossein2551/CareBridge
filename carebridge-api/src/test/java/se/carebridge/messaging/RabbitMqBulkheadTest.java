package se.carebridge.messaging;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.InjectMock;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;
import org.eclipse.microprofile.faulttolerance.exceptions.BulkheadException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@QuarkusTest
class RabbitMqBulkheadTest {

    @Inject
    RabbitMqPublisher publisher;

    @InjectMock
    RabbitMqConnectionManager connectionManager;

    @Test
    void rejectsThirdConcurrentPublicationAndRecovers()
            throws Exception {

        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);

        Connection connection = mock(Connection.class);

        when(connectionManager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel()).thenAnswer(invocation -> {

            Channel channel = mock(Channel.class);

            doAnswer(call -> {
                entered.countDown();

                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError(
                        "Publication release timed out"
                    );
                }

                return null;

            }).when(channel).waitForConfirmsOrDie(anyLong());

            return channel;
        });

        try {
            var first = executor.submit(() -> {
                publish();
                return null;
            });

            var second = executor.submit(() -> {
                publish();
                return null;
            });

            assertTrue(
                entered.await(5, TimeUnit.SECONDS),
                "Both publications must be active"
            );

            assertThrows(
                BulkheadException.class,
                this::publish
            );

            verify(connectionManager, times(2))
                .getConnection();

            release.countDown();

            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);

            assertDoesNotThrow(this::publish);

            verify(connectionManager, times(3))
                .getConnection();

        } finally {
            release.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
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