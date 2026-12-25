package se.carebridge.outbox;

import java.io.IOException;
import org.eclipse.microprofile.faulttolerance.exceptions.CircuitBreakerOpenException;
import org.eclipse.microprofile.faulttolerance.exceptions.BulkheadException;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

import com.rabbitmq.client.AlreadyClosedException;
import com.rabbitmq.client.ShutdownSignalException;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class OutboxFailureClassifier {

    public OutboxFailureType classify(Throwable failure) {

        Objects.requireNonNull(
            failure,
            "Failure must not be null"
        );

        if (failure instanceof InterruptedException) {

            return OutboxFailureType.INTERRUPTED;
        }

        if (failure instanceof PermanentOutboxException) {

            return OutboxFailureType.PERMANENT;
        }

        if (failure instanceof BulkheadException
                || failure instanceof CircuitBreakerOpenException
                || failure instanceof IOException
                || failure instanceof TimeoutException
                || failure instanceof AlreadyClosedException
                || failure instanceof ShutdownSignalException) {

            return OutboxFailureType.TRANSIENT;
        }

        return OutboxFailureType.UNEXPECTED;
    }
}
