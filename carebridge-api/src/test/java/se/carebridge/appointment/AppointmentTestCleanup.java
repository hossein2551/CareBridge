package se.carebridge.appointment;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import se.carebridge.outbox.OutboxEventEntity;

@ApplicationScoped
public class AppointmentTestCleanup {

  @Inject
  @ConfigProperty(name = "quarkus.datasource.jdbc.url")
  String databaseUrl;

  @Transactional
  public void deleteAppointment(Long id) {

    if (!databaseUrl.matches(
        "^jdbc:postgresql://(127\\.0\\.0\\.1|localhost):5432/carebridge_test_db$")) {
      throw new IllegalStateException(
          "Cleanup is only allowed in carebridge_test_db");
    }

    OutboxEventEntity.delete(
        "aggregateType = ?1 and aggregateId = ?2",
        "Appointment",
        id
    );

    AppointmentEntity.deleteById(id);
  }
}
