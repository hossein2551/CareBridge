package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

final class NotificationCommitBarrier
        extends NotificationMessageHandler {

    private final NotificationMessageHandler delegate;

    private final CountDownLatch firstCommit =
        new CountDownLatch(1);

    private final CountDownLatch releaseFirstDelivery =
        new CountDownLatch(1);

    private final CountDownLatch duplicateProcessed =
        new CountDownLatch(1);

    private final AtomicInteger deliveryCount =
        new AtomicInteger();

    private final AtomicReference<Outcome> firstOutcome =
        new AtomicReference<>();

    private final AtomicReference<Outcome> secondOutcome =
        new AtomicReference<>();

    NotificationCommitBarrier(
            NotificationMessageHandler delegate) {

        this.delegate = Objects.requireNonNull(delegate);
    }

    @Override
    public Outcome handle(
            String routingKey,
            AMQP.BasicProperties properties,
            byte[] body) {

        int deliveryNumber =
            deliveryCount.incrementAndGet();

        Outcome outcome = delegate.handle(
            routingKey,
            properties,
            body
        );

        if (deliveryNumber == 1) {

            firstOutcome.set(outcome);

            firstCommit.countDown();

            if (outcome != Outcome.CREATED) {
                return outcome;
            }

            try {

                if (!releaseFirstDelivery.await(
                        120, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                        "Commit barrier release timed out"
                    );
                }

            } catch (InterruptedException exception) {

                Thread.currentThread().interrupt();

                throw new IllegalStateException(
                    "Commit barrier interrupted",
                    exception
                );
            }

        } else if (deliveryNumber == 2) {

            secondOutcome.set(outcome);

            duplicateProcessed.countDown();
        }

        return outcome;
    }

    boolean awaitFirstCommit(Duration timeout)
            throws InterruptedException {

        return firstCommit.await(
            timeout.toMillis(),
            TimeUnit.MILLISECONDS
        );
    }

    void release() {
        releaseFirstDelivery.countDown();
    }

    boolean awaitDuplicate(Duration timeout)
            throws InterruptedException {

        return duplicateProcessed.await(
            timeout.toMillis(),
            TimeUnit.MILLISECONDS
        );
    }

    int getDeliveryCount() {
        return deliveryCount.get();
    }

    Outcome getFirstOutcome() {
        return firstOutcome.get();
    }

    Outcome getSecondOutcome() {
        return secondOutcome.get();
    }
}