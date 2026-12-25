package se.carebridge.outbox;

import org.junit.jupiter.api.Test;
import org.eclipse.microprofile.faulttolerance.exceptions.BulkheadException;
import org.eclipse.microprofile.faulttolerance.exceptions.CircuitBreakerOpenException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OutboxCircuitBreakerClassificationTest {

    @Test
    void openCircuitIsTransientFailure() {
        assertEquals(
            OutboxFailureType.TRANSIENT,
            new OutboxFailureClassifier().classify(
                new CircuitBreakerOpenException()
            )
        );
    }

    @Test
    void bulkheadRejectionIsTransientFailure() {
        assertEquals(
            OutboxFailureType.TRANSIENT,
            new OutboxFailureClassifier().classify(
                new BulkheadException()
            )
        );
    }
}