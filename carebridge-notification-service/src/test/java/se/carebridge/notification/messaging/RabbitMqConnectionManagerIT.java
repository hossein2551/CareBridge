package se.carebridge.notification.messaging;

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

    private RabbitMqConnectionFactory factory;
    private RabbitMqConnectionManager manager;

    @BeforeEach
    void configureManager() {

        String username = System.getenv("RABBITMQ_USER");
        String password = System.getenv("RABBITMQ_PASSWORD");

        assertNotNull(username);
        assertFalse(username.isBlank());

        assertNotNull(password);
        assertFalse(password.isBlank());

        factory = new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = username;
        factory.password = Optional.of(password);
        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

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
    void shouldInitiallyBeDisconnected() {

        assertFalse(manager.isConnected());
    }

    @Test
    void shouldEstablishConnection()
            throws Exception {

        Connection connection = manager.getConnection();

        assertNotNull(connection);
        assertTrue(connection.isOpen());
        assertTrue(manager.isConnected());
        assertEquals(5673, connection.getPort());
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
    void shouldReplaceApplicationClosedConnection()
            throws Exception {

        Connection first = manager.getConnection();

        first.close();

        assertFalse(first.isOpen());
        assertFalse(manager.isConnected());

        Connection second = manager.getConnection();

        assertNotSame(first, second);
        assertTrue(second.isOpen());
        assertTrue(manager.isConnected());
    }

    @Test
    void shouldCloseConnectionOnShutdown()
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

        assertDoesNotThrow(manager::close);
        assertDoesNotThrow(manager::close);

        assertFalse(manager.isConnected());
    }

    @Test
    void shouldReuseConnectionAcrossConcurrentThreads()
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

                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                            "Start signal timed out"
                        );
                    }

                    return manager.getConnection();
                }));
            }

            assertTrue(
                ready.await(10, TimeUnit.SECONDS)
            );

            start.countDown();

            Connection expected = futures.get(0)
                .get(30, TimeUnit.SECONDS);

            for (var future : futures) {

                assertSame(
                    expected,
                    future.get(30, TimeUnit.SECONDS)
                );
            }

            assertTrue(expected.isOpen());
            assertTrue(manager.isConnected());

            System.out.println(
                "Concurrent connection test: "
                + workers
                + " workers shared one RabbitMQ connection"
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
                )
            );
        }
    }
}
