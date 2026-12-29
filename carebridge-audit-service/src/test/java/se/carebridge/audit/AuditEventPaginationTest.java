package se.carebridge.audit;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventPaginationTest {

    private static final Instant BASE_TIME =
        Instant.parse("2026-01-01T10:00:00Z");

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void verifyTestDatabase() {
        AuditTestDatabaseGuard.verify(entityManager);
    }

    private AuditEventEntity insertEvent(
            UUID id,
            Instant recordedAt) {

        AuditEventEntity event = AuditTestData.createEvent(
            UUID.randomUUID(),
            1001L,
            2001L
        );

        event.id = id;

        AuditTestData.insertAt(
            entityManager,
            event,
            recordedAt
        );

        return event;
    }

    private List<UUID> insertEvents(int count) {

        List<UUID> expected = new ArrayList<>();

        for (int i = 0; i < count; i++) {

            AuditEventEntity event = insertEvent(
                UUID.randomUUID(),
                BASE_TIME.plusSeconds(i)
            );

            expected.addFirst(event.id);
        }

        return expected;
    }

    private List<UUID> ids(List<AuditEventEntity> events) {

        return events.stream()
            .map(event -> event.id)
            .toList();
    }

    private List<BiFunction<Integer, Integer,
            List<AuditEventEntity>>> queries() {

        return List.of(
            repository::findRecent,

            (offset, limit) -> repository.findByAggregate(
                "Appointment", 1001L, offset, limit),

            (offset, limit) -> repository.findByEventType(
                "AppointmentCreated", offset, limit),

            (offset, limit) -> repository.findByHealthcareUnit(
                2001L, offset, limit),

            (offset, limit) -> repository.findByRecordedAtBetween(
                BASE_TIME,
                BASE_TIME.plusSeconds(1000),
                offset,
                limit)
        );
    }

    private void verifyPages(
            BiFunction<Integer, Integer,
                List<AuditEventEntity>> query) {

        List<UUID> expected = insertEvents(5);

        List<UUID> first = ids(query.apply(0, 2));
        List<UUID> second = ids(query.apply(2, 2));
        List<UUID> third = ids(query.apply(4, 2));

        assertEquals(expected.subList(0, 2), first);
        assertEquals(expected.subList(2, 4), second);
        assertEquals(expected.subList(4, 5), third);

        List<UUID> combined = new ArrayList<>();

        combined.addAll(first);
        combined.addAll(second);
        combined.addAll(third);

        assertEquals(expected, combined);
        assertEquals(5, combined.stream().distinct().count());
    }

    @Test
    @TestTransaction
    void shouldReturnNewestEventsFirst() {

        List<UUID> expected = insertEvents(5);

        assertEquals(
            expected,
            ids(repository.findRecent(0, 100))
        );
    }

    @Test
    @TestTransaction
    void shouldSortIdenticalTimestampsByIdDescending() {

        UUID first = UUID.fromString(
            "00000000-0000-0000-0000-000000000001"
        );

        UUID second = UUID.fromString(
            "00000000-0000-0000-0000-000000000002"
        );

        UUID third = UUID.fromString(
            "00000000-0000-0000-0000-000000000003"
        );

        insertEvent(second, BASE_TIME);
        insertEvent(first, BASE_TIME);
        insertEvent(third, BASE_TIME);

        List<UUID> expected = List.of(third, second, first);

        for (var query : queries()) {

            assertEquals(
                expected,
                ids(query.apply(0, 100))
            );

            assertEquals(
                List.of(third, second),
                ids(query.apply(0, 2))
            );

            assertEquals(
                List.of(first),
                ids(query.apply(2, 2))
            );
        }
    }

    @Test
    @TestTransaction
    void shouldPaginateRecentEvents() {

        verifyPages(repository::findRecent);
    }

    @Test
    @TestTransaction
    void shouldPaginateAggregateEvents() {

        verifyPages(
            (offset, limit) -> repository.findByAggregate(
                "Appointment", 1001L, offset, limit
            )
        );
    }

    @Test
    @TestTransaction
    void shouldPaginateEventTypes() {

        verifyPages(
            (offset, limit) -> repository.findByEventType(
                "AppointmentCreated", offset, limit
            )
        );
    }

    @Test
    @TestTransaction
    void shouldPaginateHealthcareUnitEvents() {

        verifyPages(
            (offset, limit) -> repository.findByHealthcareUnit(
                2001L, offset, limit
            )
        );
    }

    @Test
    @TestTransaction
    void shouldPaginateTimeRangeEvents() {

        verifyPages(
            (offset, limit) -> repository.findByRecordedAtBetween(
                BASE_TIME,
                BASE_TIME.plusSeconds(60),
                offset,
                limit
            )
        );
    }

    @Test
    @TestTransaction
    void shouldReturnEmptyPageBeyondAvailableEvents() {

        insertEvents(3);

        for (var query : queries()) {

            assertTrue(query.apply(3, 10).isEmpty());
            assertTrue(query.apply(100, 10).isEmpty());
        }
    }

    @Test
    @TestTransaction
    void shouldRespectMaximumPageSize() {

        List<UUID> expected = insertEvents(101);

        for (var query : queries()) {

            assertEquals(
                expected.subList(0, 100),
                ids(query.apply(0, 100))
            );

            assertEquals(
                expected.subList(100, 101),
                ids(query.apply(100, 100))
            );
        }
    }

    @Test
    void shouldRejectNegativeOffset() {

        for (var query : queries()) {

            assertThrows(
                IllegalArgumentException.class,
                () -> query.apply(-1, 10)
            );
        }
    }

    @Test
    void shouldRejectZeroPageSize() {

        for (var query : queries()) {

            assertThrows(
                IllegalArgumentException.class,
                () -> query.apply(0, 0)
            );
        }
    }

    @Test
    void shouldRejectInvalidPageSizes() {

        for (var query : queries()) {

            assertThrows(
                IllegalArgumentException.class,
                () -> query.apply(0, -1)
            );

            assertThrows(
                IllegalArgumentException.class,
                () -> query.apply(0, 101)
            );

            assertThrows(
                IllegalArgumentException.class,
                () -> query.apply(0, Integer.MAX_VALUE)
            );
        }
    }
}
