package se.carebridge.outbox;

import java.util.List;

import org.hibernate.Session;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

@ApplicationScoped
public class OutboxRepository {

    @Inject
    EntityManager entityManager;

    @Transactional(Transactional.TxType.MANDATORY)
    public List<OutboxEventEntity> findPendingEventsForUpdate(
            int batchSize) {

        if (batchSize <= 0) {
            throw new IllegalArgumentException(
                "Batch size must be greater than zero"
            );
        }

        Session session = entityManager.unwrap(Session.class);

        return session.createNativeQuery("""
            SELECT *
            FROM outbox_events
            WHERE status = 'PENDING'
              AND (
                  next_retry_at IS NULL
                  OR next_retry_at <= CURRENT_TIMESTAMP
              )
            ORDER BY created_at ASC, id ASC
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, OutboxEventEntity.class)
            .setParameter("batchSize", batchSize)
            .getResultList();
    }
}