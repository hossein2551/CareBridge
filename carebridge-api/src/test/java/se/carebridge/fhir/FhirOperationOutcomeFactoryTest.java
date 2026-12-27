package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class FhirOperationOutcomeFactoryTest {

    private static final FhirValidationService validator =
        new FhirValidationService();

    private final FhirOperationOutcomeFactory factory =
        new FhirOperationOutcomeFactory();

    private final FhirMapper mapper = new FhirMapper();

    @ParameterizedTest
    @CsvSource({
        "400, INVALID",
        "401, LOGIN",
        "403, FORBIDDEN",
        "404, NOTFOUND",
        "405, NOTSUPPORTED",
        "406, NOTSUPPORTED",
        "409, CONFLICT",
        "415, NOTSUPPORTED",
        "422, PROCESSING",
        "429, THROTTLED",
        "500, EXCEPTION",
        "503, TRANSIENT"
    })
    void createsValidOperationOutcome(
            int status, String expectedCode) {

        var outcome = factory.fromStatus(status);

        assertEquals(1, outcome.getIssue().size());

        var issue = outcome.getIssueFirstRep();

        assertEquals(
            OperationOutcome.IssueSeverity.ERROR,
            issue.getSeverity());

        assertEquals(
            expectedCode, issue.getCode().name());

        assertFalse(issue.getDiagnostics().isBlank());

        var result = validator.validate(outcome);

        assertTrue(result.isSuccessful(),
            () -> result.getMessages().toString());

        String json = mapper.toJson(outcome);

        var parsed = FhirContext.forR4Cached()
            .newJsonParser()
            .parseResource(OperationOutcome.class, json);

        assertEquals(
            issue.getCode(),
            parsed.getIssueFirstRep().getCode());

        assertEquals(
            issue.getDiagnostics(),
            parsed.getIssueFirstRep().getDiagnostics());
    }
}
