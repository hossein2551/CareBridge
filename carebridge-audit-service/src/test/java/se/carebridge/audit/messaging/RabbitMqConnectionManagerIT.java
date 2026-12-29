package se.carebridge.audit.messaging;

import com.rabbitmq.client.Connection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMqConnectionManagerIT {

    private RabbitMqConnectionManager manager;

    @BeforeEach
    void configureManager() {

        String username =
            System.getenv("RABBITMQ_USER");

        String password =
            System.getenv("RABBITMQ_PASSWORD");

        assertNotNull(username);
        assertFalse(username.isBlank());

        assertNotNull(password);
        assertFalse(password.isBlank());

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.enabled = true;
        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = username;
        factory.password = Optional.of(password);
        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;

        manager = new RabbitMqConnectionManager();

        manager.connectionFactory = factory;
    }

    @AfterEach
    void cleanup() {

        if (manager != null) {
            manager.close();
        }
    }

    @Test
    void shouldStartWithoutConnection() {

        assertFalse(manager.isConnected());
    }

    @Test
    void shouldEstablishConnectionOnDemand()
            throws Exception {

        Connection connection =
            manager.getConnection();

        assertNotNull(connection);
        assertTrue(connection.isOpen());
        assertTrue(manager.isConnected());

        assertEquals(
            5673,
            connection.getPort()
        );
    }

    @Test
    void shouldReuseExistingConnection()
            throws Exception {

        Connection first =
            manager.getConnection();

        Connection second =
            manager.getConnection();

        Connection third =
            manager.getConnection();

        assertSame(first, second);
        assertSame(first, third);
        assertTrue(first.isOpen());

        System.out.println(
            "RabbitMQ connection reuse: VERIFIED"
        );
    }

    @Test
    void shouldReplaceApplicationClosedConnection()
            throws Exception {

        Connection first =
            manager.getConnection();

        first.close();

        assertFalse(first.isOpen());
        assertFalse(manager.isConnected());

        Connection replacement =
            manager.getConnection();

        assertNotSame(first, replacement);
        assertTrue(replacement.isOpen());
        assertTrue(manager.isConnected());

        System.out.println(
            "Application-closed connection replacement: VERIFIED"
        );
    }

    @Test
    void shouldReportConnectionStatusCorrectly()
            throws Exception {

        assertFalse(manager.isConnected());

        Connection connection =
            manager.getConnection();

        assertTrue(manager.isConnected());

        connection.close();

        assertFalse(manager.isConnected());
    }

    @Test
    void shouldCloseConnectionDuringShutdown()
            throws Exception {

        Connection connection =
            manager.getConnection();

        assertTrue(connection.isOpen());

        manager.close();

        assertFalse(connection.isOpen());
        assertFalse(manager.isConnected());

        assertDoesNotThrow(manager::close);

        System.out.println(
            "Safe RabbitMQ shutdown: VERIFIED"
        );
    }

    @Test
    void shouldRejectConnectionAfterShutdown() {

        manager.close();

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> manager.getConnection()
        );

        assertEquals(
            "Audit RabbitMQ connection manager is shutting down",
            failure.getMessage()
        );

        assertFalse(manager.isConnected());
    }

    @Test
    void shouldShareConnectionAcrossConcurrentCalls()
            throws Exception {

        int workers = 5;

        ExecutorService executor =
            Executors.newFixedThreadPool(workers);

        CountDownLatch ready =
            new CountDownLatch(workers);

        CountDownLatch start =
            new CountDownLatch(1);

        List<Future<Connection>> futures =
            new ArrayList<>();

        try {

            for (int i = 0; i < workers; i++) {

                futures.add(executor.submit(() -> {

                    ready.countDown();

                    if (!start.await(
                            15, TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                            "Concurrent start timed out"
                        );
                    }

                    return manager.getConnection();
                }));
            }

            assertTrue(
                ready.await(15, TimeUnit.SECONDS),
                "Workers did not become ready"
            );

            start.countDown();

            List<Connection> connections =
                new ArrayList<>();

            for (Future<Connection> future : futures) {

                connections.add(
                    future.get(30, TimeUnit.SECONDS)
                );
            }

            assertEquals(
                workers,
                connections.size()
            );

            Connection first =
                connections.get(0);

            for (Connection connection : connections) {

                assertSame(first, connection);
                assertTrue(connection.isOpen());
            }

            assertTrue(manager.isConnected());

            System.out.println(
                "Concurrent connection requests: 5"
            );

            System.out.println(
                "Shared connection instance: VERIFIED"
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                executor.awaitTermination(
                    30, TimeUnit.SECONDS
                ),
                "Concurrent workers did not terminate"
            );
        }
    }
}
