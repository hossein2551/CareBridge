
package se.carebridge.security;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

import jakarta.inject.Inject;
import io.quarkus.test.InjectMock;
import org.eclipse.microprofile.jwt.JsonWebToken;
import static org.mockito.Mockito.when;


import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import se.carebridge.healthcare.HealthcareUnitTestCleanup;
import se.carebridge.healthcare.HealthcareUnitService;
import se.carebridge.healthcare.dto.HealthcareUnitRequest;

import java.util.UUID;



import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
public class HealthcareAccessServiceTest {

  @Inject
  HealthcareAccessService accessService;

  @InjectMock
  JsonWebToken accessToken;

  @Inject
  HealthcareUnitService healthcareUnitService;

  @Inject
  StaffHealthcareUnitTestData testData;

  @Inject
  StaffHealthcareUnitTestCleanup assignmentCleanup;

  @Inject
  HealthcareUnitTestCleanup unitCleanup;

  @ConfigProperty(name = "quarkus.datasource.jdbc.url")
  String databaseUrl;

  private Long testAssignmentId;
  private Long testUnitId;

  @AfterEach
  void cleanUpTestData() {

    if (testAssignmentId != null) {
      assignmentCleanup.deleteAssignment(testAssignmentId);
      testAssignmentId = null;
    }

    if (testUnitId != null) {
      unitCleanup.deleteUnit(testUnitId);
      testUnitId = null;
    }
  }

  // TEST 1: Admin can access healthcare units

  @Test
  @TestSecurity(user = "test-admin", roles = { "ADMIN" })
  void adminShouldAccessAnyHealthcareUnit() {

    assertTrue(accessService.canAccessUnit(1L));
  }

  // TEST 2: Admin cannot access a null unit

  @Test
  @TestSecurity(user = "test-admin", roles = { "ADMIN" })
  void adminShouldNotAccessNullHealthcareUnit() {

    assertFalse(accessService.canAccessUnit(null));
  }

  // TEST 3: Doctor cannot access a null unit

  @Test
  @TestSecurity(user = "test-doctor", roles = { "DOCTOR" })
  void doctorShouldNotAccessNullHealthcareUnit() {

    assertFalse(accessService.canAccessUnit(null));
  }

  // TEST 4: Doctor cannot access an unassigned unit

  @Test
  @TestSecurity(user = "test-doctor", roles = { "DOCTOR" })
  void doctorShouldNotAccessUnassignedHealthcareUnit() {

    when(accessToken.getSubject())
        .thenReturn("test-doctor-without-access");

    assertFalse(accessService.canAccessUnit(999999L));
  }

  // TEST 5: Doctor can access an assigned unit
  // and cannot access another unit

  @Test
  @TestSecurity(user = "test-doctor", roles = { "DOCTOR" })
  void doctorShouldOnlyAccessAssignedHealthcareUnit() {

    when(accessToken.getSubject())
        .thenReturn("test-doctor-with-access");

    // Verify that we are using the test database.
    assertEquals(
        "jdbc:postgresql://127.0.0.1:5432/carebridge_test_db",
        databaseUrl);

    // Create a fictional healthcare unit.
    String unique = UUID.randomUUID().toString();

    testUnitId = healthcareUnitService.createUnit(
        new HealthcareUnitRequest(
            "Security Test Unit",
            "Kalmar",
            "SEC-" + unique
        )
    ).id();

    // Assign the healthcare unit to the doctor.
    testAssignmentId = testData.createAssignment(
        "test-doctor-with-access",
        testUnitId);

        io.restassured.RestAssured.given()
            .when()
            .get("/fhir/Organization/" + testUnitId)
            .then()
            .statusCode(200);

        io.restassured.RestAssured.given()
            .when()
            .get("/fhir/Organization/999999")
            .then()
            .statusCode(403);
        assertFalse(accessService.canAccessUnit(999999L));

        assertTrue(
            accessService.hasAssignment(
                "test-doctor-with-access",
                testUnitId
            ),
            "Doctor must have access to the assigned unit"
        );

        assertFalse(
            accessService.hasAssignment(
                "test-doctor-with-access",
                999999L
            ),
            "Doctor must not have access to another unit"
        );
    }
}