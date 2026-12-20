package se.carebridge.audit.messaging;

import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ShutdownSignalException;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

@ApplicationScoped
public class RabbitMqConnectionManager {

    @Inject
    RabbitMqConnectionFactory connectionFactory;

    private Connection connection;

    private boolean shuttingDown;

    public synchronized Connection getConnection()
            throws IOException, TimeoutException {

        if (shuttingDown) {

            throw new IllegalStateException(
                "Audit RabbitMQ connection manager is shutting down"
            );
        }

        if (connection != null && !connection.isOpen()) {

            ShutdownSignalException reason =
                connection.getCloseReason();

            if (reason != null
                    && reason.isInitiatedByApplication()) {

                connection = null;
            }
        }

        if (connection == null) {

            connection =
                connectionFactory.createConnection();
        }

        if (connection == null) {

            throw new IOException(
                "RabbitMQ connection could not be created"
            );
        }

        if (!connection.isOpen()) {

            throw new IOException(
                "RabbitMQ connection is currently unavailable"
            );
        }

        return connection;
    }

    public synchronized boolean isConnected() {

        return !shuttingDown
            && connection != null
            && connection.isOpen();
    }

    @PreDestroy
    public synchronized void close() {

        if (shuttingDown) {
            return;
        }

        shuttingDown = true;

        Connection current = connection;

        connection = null;

        if (current != null) {

            current.abort(5000);
        }
    }
}
