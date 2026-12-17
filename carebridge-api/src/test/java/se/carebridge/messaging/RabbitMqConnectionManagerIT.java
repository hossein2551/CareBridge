package se.carebridge.messaging;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.rabbitmq.client.Connection;

class RabbitMqConnectionManagerIT {

    private RabbitMqConnectionManager manager;

    @BeforeEach
    void setUp() {

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5672;
        factory.username = System.getenv()
            .getOrDefault("RABBITMQ_USER", "carebridge");

        factory.password = Optional.ofNullable(
            System.getenv("RABBITMQ_PASSWORD")
        );

        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

        manager = new RabbitMqConnectionManager();
        manager.connectionFactory = factory;
    }

    @AfterEach
    void tearDown() {
        manager.close();
    }

    @Test
    void shouldNotConnectBeforeFirstRequest() {
        assertFalse(manager.isConnected());
    }

    @Test
    void shouldCreateConnectionOnFirstRequest()
            throws Exception {

        Connection connection = manager.getConnection();

        assertTrue(connection.isOpen());
        assertTrue(manager.isConnected());
    }

    @Test
    void shouldReuseExistingConnection()
            throws Exception {

        Connection first = manager.getConnection();
        Connection second = manager.getConnection();

        assertSame(first, second);
        assertTrue(manager.isConnected());
    }

    @Test
    void shouldCloseConnectionCorrectly()
            throws Exception {

        Connection connection = manager.getConnection();

        manager.close();

        assertFalse(connection.isOpen());
        assertFalse(manager.isConnected());
    }

    @Test
    void shouldRejectConnectionAfterShutdown() {

        manager.close();

        assertThrows(
            IllegalStateException.class,
            manager::getConnection
        );
    }

    @Test
    void shouldAllowRepeatedShutdown()
            throws Exception {

        manager.getConnection();

        manager.close();
        manager.close();

        assertFalse(manager.isConnected());
    }

    @Test
    void shouldReuseConnectionAcrossConcurrentRequests()
            throws Exception {

        int requestCount = 20;

        ExecutorService executor =
            Executors.newFixedThreadPool(requestCount);

        CountDownLatch ready =
            new CountDownLatch(requestCount);

        CountDownLatch start =
            new CountDownLatch(1);

        List<Future<Connection>> results =
            new ArrayList<>();

        try {
            for (int i = 0; i < requestCount; i++) {

                results.add(executor.submit(() -> {
                    ready.countDown();

                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                            "Concurrent test start timed out"
                        );
                    }

                    return manager.getConnection();
                }));
            }

            assertTrue(
                ready.await(10, TimeUnit.SECONDS)
            );

            start.countDown();

            Connection expected = results.get(0)
                .get(15, TimeUnit.SECONDS);

            for (Future<Connection> result : results) {
                assertSame(
                    expected,
                    result.get(15, TimeUnit.SECONDS)
                );
            }

            assertTrue(expected.isOpen());
            assertTrue(manager.isConnected());

        } finally {
            start.countDown();
            executor.shutdownNow();
            executor.awaitTermination(
                10, TimeUnit.SECONDS
            );
        }
    }
    @Test
void shouldReplaceConnectionClosedByApplication()
        throws Exception {

    Connection original = manager.getConnection();

    org.junit.jupiter.api.Assertions.assertTrue(
        original.isOpen()
    );

    original.close();

    org.junit.jupiter.api.Assertions.assertFalse(
        original.isOpen()
    );

    org.junit.jupiter.api.Assertions.assertFalse(
        manager.isConnected()
    );

    Connection replacement = manager.getConnection();

    org.junit.jupiter.api.Assertions.assertNotSame(
        original, replacement
    );

    org.junit.jupiter.api.Assertions.assertTrue(
        replacement.isOpen()
    );

    org.junit.jupiter.api.Assertions.assertTrue(
        manager.isConnected()
    );

    org.junit.jupiter.api.Assertions.assertSame(
        replacement, manager.getConnection()
    );
}
}