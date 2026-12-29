package se.carebridge.outbox;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.util.concurrent.TimeoutException;

import com.rabbitmq.client.AlreadyClosedException;
import com.rabbitmq.client.ShutdownSignalException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OutboxFailureClassifierTest {

    private OutboxFailureClassifier classifier;

    @BeforeEach
    void setUp() {

        classifier = new OutboxFailureClassifier();
    }

    @Test
    void shouldClassifyIOExceptionAsTransient() {

        assertEquals(
            OutboxFailureType.TRANSIENT,
            classifier.classify(
                new IOException("Broker unavailable")
            )
        );
    }

    @Test
    void shouldClassifyTimeoutAsTransient() {

        assertEquals(
            OutboxFailureType.TRANSIENT,
            classifier.classify(
                new TimeoutException("Confirmation timeout")
            )
        );
    }

    @Test
    void shouldClassifyConnectionFailureAsTransient() {

        assertEquals(
            OutboxFailureType.TRANSIENT,
            classifier.classify(
                new ConnectException("Connection refused")
            )
        );
    }

    @Test
    void shouldClassifySocketFailureAsTransient() {

        assertEquals(
            OutboxFailureType.TRANSIENT,
            classifier.classify(
                new SocketException("Connection reset")
            )
        );
    }

    @Test
    void shouldClassifyRabbitMqShutdownAsTransient() {

        ShutdownSignalException failure =
            new ShutdownSignalException(
                true,
                false,
                null,
                null
            );

        assertEquals(
            OutboxFailureType.TRANSIENT,
            classifier.classify(failure)
        );
    }

    @Test
    void shouldClassifyClosedConnectionAsTransient() {

        ShutdownSignalException shutdown =
            new ShutdownSignalException(
                true,
                false,
                null,
                null
            );

        AlreadyClosedException failure =
            new AlreadyClosedException(shutdown);

        assertEquals(
            OutboxFailureType.TRANSIENT,
            classifier.classify(failure)
        );
    }

    @Test
    void shouldClassifyPermanentOutboxFailure() {

        assertEquals(
            OutboxFailureType.PERMANENT,
            classifier.classify(
                new PermanentOutboxException(
                    "Unsupported event type"
                )
            )
        );
    }

    @Test
    void shouldClassifyInterruptedException() {

        assertEquals(
            OutboxFailureType.INTERRUPTED,
            classifier.classify(
                new InterruptedException(
                    "Publishing interrupted"
                )
            )
        );
    }

    @Test
    void shouldClassifyIllegalArgumentAsUnexpected() {

        assertEquals(
            OutboxFailureType.UNEXPECTED,
            classifier.classify(
                new IllegalArgumentException(
                    "Unexpected invalid argument"
                )
            )
        );
    }

    @Test
    void shouldClassifyIllegalStateAsUnexpected() {

        assertEquals(
            OutboxFailureType.UNEXPECTED,
            classifier.classify(
                new IllegalStateException(
                    "Unexpected application state"
                )
            )
        );
    }

    @Test
    void shouldClassifyNullPointerAsUnexpected() {

        assertEquals(
            OutboxFailureType.UNEXPECTED,
            classifier.classify(
                new NullPointerException(
                    "Unexpected null value"
                )
            )
        );
    }

    @Test
    void shouldClassifyUnknownExceptionAsUnexpected() {

        assertEquals(
            OutboxFailureType.UNEXPECTED,
            classifier.classify(
                new Exception("Unknown failure")
            )
        );
    }

    @Test
    void shouldRejectNullFailure() {

        assertThrows(
            NullPointerException.class,
            () -> classifier.classify(null)
        );
    }

    @Test
    void shouldNotAutomaticallyClassifyWrappedFailure() {

        RuntimeException failure =
            new RuntimeException(
                new IOException("Broker unavailable")
            );

        assertEquals(
            OutboxFailureType.UNEXPECTED,
            classifier.classify(failure)
        );
    }
}
