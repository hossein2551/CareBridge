package se.carebridge.outbox;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class OutboxConcurrencyTest {

    @Inject
    OutboxRepository repository;

    private final List<UUID> createdIds = new ArrayList<>();

    @BeforeEach
    void prepareEvents() {

        String databaseUrl = ConfigProvider.getConfig()
            .getValue(
                "quarkus.datasource.jdbc.url",
                String.class
            );

        if (!databaseUrl.matches(
                "^jdbc:postgresql://(127\\.0\\.0\\.1|localhost):5432/carebridge_test_db$")) {

            throw new IllegalStateException(
                "Tests must use the CareBridge test database"
            );
        }

        QuarkusTransaction.requiringNew().run(() -> {

            assertEquals(
                0L,
                OutboxEventEntity.count(),
                "Outbox test table must be empty"
            );

            Instant now = Instant.now();

            for (int i = 0; i < 4; i++) {

                OutboxEventEntity event =
                    new OutboxEventEntity();

                event.aggregateType = "Appointment";
                event.aggregateId = (long) i + 1;
                event.eventType = "AppointmentCreated";
                event.payload =
                    "{\"appointmentId\":" + (i + 1) + "}";

                event.status = OutboxStatus.PENDING;
                event.createdAt = now.plusSeconds(i);

                event.persist();

                createdIds.add(event.id);
            }
        });
    }

    @AfterEach
    void cleanup() {

        if (createdIds.isEmpty()) {
            return;
        }

        QuarkusTransaction.requiringNew().run(() -> {

            for (UUID id : createdIds) {
                OutboxEventEntity.deleteById(id);
            }
        });

        createdIds.clear();
    }

    @Test
    void shouldSkipEventsLockedByAnotherTransaction()
            throws Exception {

        ExecutorService executor =
            Executors.newFixedThreadPool(2);

        CountDownLatch firstTransactionLocked =
            new CountDownLatch(1);

        CountDownLatch releaseFirstTransaction =
            new CountDownLatch(1);

        try {

            Future<List<UUID>> firstFuture =
                executor.submit(() ->
                    QuarkusTransaction.requiringNew()
                        .call(() -> {

                            List<UUID> ids =
                                repository
                                    .findPendingEventsForUpdate(2)
                                    .stream()
                                    .map(event -> event.id)
                                    .toList();

                            firstTransactionLocked.countDown();

                            try {
                                if (!releaseFirstTransaction.await(
                                        20, TimeUnit.SECONDS)) {

                                    throw new IllegalStateException(
                                        "Timed out waiting for release"
                                    );
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(e);
                            }

                            return ids;
                        })
                );

            assertTrue(
                firstTransactionLocked.await(
                    10, TimeUnit.SECONDS
                ),
                "First transaction did not acquire locks"
            );

            Future<List<UUID>> secondFuture =
                executor.submit(() ->
                    QuarkusTransaction.requiringNew()
                        .call(() ->
                            repository
                                .findPendingEventsForUpdate(2)
                                .stream()
                                .map(event -> event.id)
                                .toList()
                        )
                );

            List<UUID> secondIds =
                secondFuture.get(10, TimeUnit.SECONDS);

            releaseFirstTransaction.countDown();

            List<UUID> firstIds =
                firstFuture.get(10, TimeUnit.SECONDS);

            assertEquals(2, firstIds.size());
            assertEquals(2, secondIds.size());

            assertTrue(
                firstIds.stream().noneMatch(secondIds::contains),
                "Transactions must not select the same events"
            );

            HashSet<UUID> allIds =
                new HashSet<>(firstIds);

            allIds.addAll(secondIds);

            assertEquals(4, allIds.size());
            assertEquals(new HashSet<>(createdIds), allIds);

            System.out.println(
                "Transaction A selected: " + firstIds
            );

            System.out.println(
                "Transaction B selected: " + secondIds
            );

            System.out.println(
                "Concurrency test passed: no overlapping events"
            );

        } finally {

            releaseFirstTransaction.countDown();

            executor.shutdownNow();

            assertTrue(
                executor.awaitTermination(
                    30, TimeUnit.SECONDS
                ),
                "Executor did not terminate"
            );
        }
    }

    @Test
    void shouldReleaseLocksAfterTransactionCompletes() {

        List<UUID> firstIds =
            QuarkusTransaction.requiringNew().call(() ->
                repository.findPendingEventsForUpdate(4)
                    .stream()
                    .map(event -> event.id)
                    .toList()
            );

        List<UUID> secondIds =
            QuarkusTransaction.requiringNew().call(() ->
                repository.findPendingEventsForUpdate(4)
                    .stream()
                    .map(event -> event.id)
                    .toList()
            );

        assertEquals(4, firstIds.size());
        assertEquals(firstIds, secondIds);

        System.out.println(
            "Database locks released successfully"
        );
    }
}