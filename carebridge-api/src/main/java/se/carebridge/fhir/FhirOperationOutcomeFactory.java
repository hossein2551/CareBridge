package se.carebridge.fhir;

import jakarta.enterprise.context.ApplicationScoped;
import org.hl7.fhir.r4.model.OperationOutcome;

@ApplicationScoped
public class FhirOperationOutcomeFactory {

    public OperationOutcome fromStatus(int status) {
        return switch (status) {
            case 400 -> create(
                OperationOutcome.IssueType.INVALID,
                "Invalid FHIR request.");

            case 401 -> create(
                OperationOutcome.IssueType.LOGIN,
                "Authentication is required.");

            case 403 -> create(
                OperationOutcome.IssueType.FORBIDDEN,
                "Access to this resource is forbidden.");

            case 404 -> create(
                OperationOutcome.IssueType.NOTFOUND,
                "FHIR resource was not found.");

            case 405 -> create(
                OperationOutcome.IssueType.NOTSUPPORTED,
                "HTTP method is not supported.");

            case 406 -> create(
                OperationOutcome.IssueType.NOTSUPPORTED,
                "Requested response format is not supported.");

            case 409 -> create(
                OperationOutcome.IssueType.CONFLICT,
                "The request conflicts with the resource state.");

            case 415 -> create(
                OperationOutcome.IssueType.NOTSUPPORTED,
                "Request content type is not supported.");

            case 422 -> create(
                OperationOutcome.IssueType.PROCESSING,
                "The resource cannot be processed.");

            case 429 -> create(
                OperationOutcome.IssueType.THROTTLED,
                "Too many requests.");

            case 503 -> create(
                OperationOutcome.IssueType.TRANSIENT,
                "Service is temporarily unavailable.");

            default -> create(
                OperationOutcome.IssueType.EXCEPTION,
                "The request could not be completed.");
        };
    }

    private OperationOutcome create(
            OperationOutcome.IssueType type,
            String diagnostics) {

        var outcome = new OperationOutcome();

        outcome.addIssue()
            .setSeverity(OperationOutcome.IssueSeverity.ERROR)
            .setCode(type)
            .setDiagnostics(diagnostics);

        return outcome;
    }
}
