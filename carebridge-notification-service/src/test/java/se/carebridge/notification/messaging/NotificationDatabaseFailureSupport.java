package se.carebridge.notification.messaging;

import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.persistence.EntityManager;

import java.util.Objects;
import java.util.UUID;

final class NotificationDatabaseFailureSupport {

    private final EntityManager entityManager;

    private final UUID eventId;

    private final String functionName;

    private final String triggerName;

    NotificationDatabaseFailureSupport(
            EntityManager entityManager,
            UUID eventId) {

        this.entityManager =
            Objects.requireNonNull(entityManager);

        this.eventId =
            Objects.requireNonNull(eventId);

        String suffix =
            eventId.toString().replace("-", "");

        this.functionName =
            "it_failure_fn_" + suffix;

        this.triggerName =
            "it_failure_trg_" + suffix;
    }

    private void verifyDatabaseIsolation() {

        Object[] identity = (Object[]) entityManager
            .createNativeQuery(
                "SELECT current_database(), current_user"
            )
            .getSingleResult();

        if (!"carebridge_notification_test_db"
                .equals(identity[0])
            || !"carebridge_notification_user"
                .equals(identity[1])) {

            throw new IllegalStateException(
                "Database failure test requires isolated test database"
            );
        }
    }

    void enableFailure() {

        QuarkusTransaction.requiringNew().run(() -> {

            verifyDatabaseIsolation();

            String functionSql = """
                CREATE FUNCTION public.%s()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $failure$
                BEGIN
                    IF NEW.event_id = '%s'::uuid THEN
                        RAISE EXCEPTION
                            'Controlled notification database failure'
                            USING ERRCODE = 'P0001';
                    END IF;

                    RETURN NEW;
                END;
                $failure$
                """.formatted(functionName, eventId);

            entityManager
                .createNativeQuery(functionSql)
                .executeUpdate();

            String triggerSql = """
                CREATE TRIGGER %s
                BEFORE INSERT ON public.notifications
                FOR EACH ROW
                EXECUTE FUNCTION public.%s()
                """.formatted(triggerName, functionName);

            entityManager
                .createNativeQuery(triggerSql)
                .executeUpdate();
        });
    }

    void disableFailure() {

        QuarkusTransaction.requiringNew().run(() -> {

            verifyDatabaseIsolation();

            entityManager.createNativeQuery(
                "DROP TRIGGER IF EXISTS "
                + triggerName
                + " ON public.notifications"
            ).executeUpdate();

            entityManager.createNativeQuery(
                "DROP FUNCTION IF EXISTS public."
                + functionName + "()"
            ).executeUpdate();
        });
    }
}