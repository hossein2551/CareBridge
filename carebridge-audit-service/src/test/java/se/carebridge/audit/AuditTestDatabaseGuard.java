package se.carebridge.audit;

import jakarta.persistence.EntityManager;

final class AuditTestDatabaseGuard {

    private static final String EXPECTED_DATABASE =
            "carebridge_audit_test_db";

    private static final String EXPECTED_USER =
            "carebridge_audit_user";

    private AuditTestDatabaseGuard() {
    }

    static void verify(EntityManager entityManager) {

        if (entityManager == null) {
            throw new IllegalArgumentException(
                "EntityManager is required"
            );
        }

        Object[] identity = (Object[]) entityManager
            .createNativeQuery(
                """
                SELECT current_database(), current_user
                """
            )
            .getSingleResult();

        String database = String.valueOf(identity[0]);
        String user = String.valueOf(identity[1]);

        if (!EXPECTED_DATABASE.equals(database)) {
            throw new IllegalStateException(
                "Unsafe test database: " + database
            );
        }

        if (!EXPECTED_USER.equals(user)) {
            throw new IllegalStateException(
                "Unexpected test database user: " + user
            );
        }
    }
}
