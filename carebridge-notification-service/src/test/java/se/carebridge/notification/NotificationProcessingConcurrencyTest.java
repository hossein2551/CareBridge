package se.carebridge.notification;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import se.carebridge.notification.event.AppointmentCreatedEvent;
import se.carebridge.notification.event.AppointmentEventParser.ParsedEvent;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationProcessingConcurrencyTest {

    @Inject
    NotificationProcessingService service;

    @Inject
    NotificationRepository repository;

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void verifyDatabaseIsolation() {

        Object[] identity = (Object[]) entityManager
            .createNativeQuery(
                "SELECT current_database(), current_user"
            )
            .getSingleResult();

        assertEquals(
            "carebridge_notification_test_db",
            identity[0]
        );

        assertEquals(
            "carebridge_notification_user",
            identity[1]
        );

        assertEquals(0L, repository.count());
    }

    private ParsedEvent createEvent(
            UUID eventId,
            long appointmentId) {

        return new ParsedEvent(
            eventId,
            new AppointmentCreatedEvent(
                appointmentId,
                999002L,
                LocalDateTime.of(2030, 1, 15, 10, 0),
                "SCHEDULED"
            )
        );
    }

    private void cleanup(UUID eventId) {

        QuarkusTransaction.requiringNew().run(() -> {
            repository.delete("eventId", eventId);
        });
    }

    @Test
    void shouldProcessConcurrentDuplicateEventsOnlyOnce()
            throws Exception {

        UUID eventId = UUID.randomUUID();

        ParsedEvent event = createEvent(
            eventId,
            999001L
        );

        int workers = 5;

        ExecutorService executor =
            Executors.newFixedThreadPool(workers);

        CountDownLatch ready =
            new CountDownLatch(workers);

        CountDownLatch start =
            new CountDownLatch(1);

        List<Future<NotificationProcessingResult>> futures =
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

                    return service.process(event);
                }));
            }

            assertTrue(
                ready.await(10, TimeUnit.SECONDS)
            );

            start.countDown();

            int created = 0;
            int duplicates = 0;

            for (var future : futures) {

                var result = future.get(
                    30,
                    TimeUnit.SECONDS
                );

                if (result ==
                        NotificationProcessingResult.CREATED) {
                    created++;
                }

                if (result ==
                        NotificationProcessingResult.DUPLICATE) {
                    duplicates++;
                }
            }

            assertEquals(1, created);
            assertEquals(4, duplicates);
            assertEquals(1L, repository.count());

            NotificationEntity notification = repository
                .findByEventId(eventId)
                .orElseThrow();

            assertEquals(
                NotificationStatus.PROCESSED,
                notification.status
            );

            assertNotNull(notification.processedAt);

            System.out.println(
                "Concurrent duplicate test: CREATED="
                + created
                + ", DUPLICATE="
                + duplicates
                + ", stored="
                + repository.count()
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

            cleanup(eventId);
        }

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRejectConcurrentConflictingEvents()
            throws Exception {

        UUID eventId = UUID.randomUUID();

        ExecutorService executor =
            Executors.newFixedThreadPool(2);

        CountDownLatch ready =
            new CountDownLatch(2);

        CountDownLatch start =
            new CountDownLatch(1);

        List<Future<String>> futures =
            new ArrayList<>();

        try {

            for (long appointmentId :
                    new long[]{999001L, 999003L}) {

                ParsedEvent event = createEvent(
                    eventId,
                    appointmentId
                );

                futures.add(executor.submit(() -> {

                    ready.countDown();

                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                            "Start signal timed out"
                        );
                    }

                    try {

                        return service.process(event).name();

                    } catch (EventConflictException exception) {

                        return "CONFLICT";
                    }
                }));
            }

            assertTrue(
                ready.await(10, TimeUnit.SECONDS)
            );

            start.countDown();

            List<String> results = new ArrayList<>();

            for (var future : futures) {

                results.add(
                    future.get(30, TimeUnit.SECONDS)
                );
            }

            assertEquals(
                1L,
                results.stream()
                    .filter("CREATED"::equals)
                    .count()
            );

            assertEquals(
                1L,
                results.stream()
                    .filter("CONFLICT"::equals)
                    .count()
            );

            assertEquals(1L, repository.count());

            System.out.println(
                "Concurrent conflict test: "
                + results
                + ", stored="
                + repository.count()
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

            cleanup(eventId);
        }

        assertEquals(0L, repository.count());
    }
}
