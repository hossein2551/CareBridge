package se.carebridge.notification.messaging;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

import org.jboss.logging.Logger;

import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ShutdownSignalException;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class RabbitMqConnectionManager {

    private static final Logger LOG =
        Logger.getLogger(RabbitMqConnectionManager.class);

    @Inject
    RabbitMqConnectionFactory connectionFactory;

    private Connection connection;
    private boolean shuttingDown;

    public synchronized Connection getConnection()
            throws IOException, TimeoutException {

        if (shuttingDown) {
            throw new IllegalStateException(
                "Notification connection manager is shutting down"
            );
        }

        if (connection != null && !connection.isOpen()) {

            ShutdownSignalException reason =
                connection.getCloseReason();

            if (reason != null &&
                    reason.isInitiatedByApplication()) {

                LOG.warn(
                    "Notification RabbitMQ connection was closed by application"
                );

                connection = null;
            }
        }

        if (connection == null) {

            connection = connectionFactory.createConnection();

            LOG.info(
                "Notification RabbitMQ connection established"
            );
        }

        if (!connection.isOpen()) {

            throw new IOException(
                "Notification RabbitMQ connection is currently unavailable"
            );
        }

        return connection;
    }

    public synchronized boolean isConnected() {

        return !shuttingDown &&
            connection != null &&
            connection.isOpen();
    }

    @PreDestroy
    public synchronized void close() {

        shuttingDown = true;

        if (connection == null) {
            return;
        }

        try {

            connection.abort(5000);

            LOG.info(
                "Notification RabbitMQ connection closed"
            );

        } finally {

            connection = null;
        }
    }
}
