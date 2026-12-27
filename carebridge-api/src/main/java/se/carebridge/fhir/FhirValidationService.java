package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.support.DefaultProfileValidationSupport;
import ca.uhn.fhir.validation.FhirValidator;
import ca.uhn.fhir.validation.ValidationResult;

import jakarta.enterprise.context.ApplicationScoped;

import org.hl7.fhir.common.hapi.validation.support.ValidationSupportChain;
import org.hl7.fhir.common.hapi.validation.support.CommonCodeSystemsTerminologyService;
import org.hl7.fhir.common.hapi.validation.support.InMemoryTerminologyServerValidationSupport;
import org.hl7.fhir.common.hapi.validation.support.PrePopulatedValidationSupport;
import org.hl7.fhir.common.hapi.validation.support.SnapshotGeneratingValidationSupport;
import org.hl7.fhir.common.hapi.validation.validator.FhirInstanceValidator;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.StructureDefinition;

import java.io.InputStream;
import java.io.IOException;
import java.util.Objects;

@ApplicationScoped
public class FhirValidationService {

    private final FhirValidator validator;

    public FhirValidationService() {
        var context = FhirContext.forR4Cached();

        var profiles = new PrePopulatedValidationSupport(context);

        for (String name : new String[] {
                "carebridge-patient",
                "carebridge-organization",
                "carebridge-appointment"
        }) {
            String path = "/fhir/profiles/" + name + ".json";

            try (InputStream input =
                    getClass().getResourceAsStream(path)) {

                if (input == null) {
                    throw new IllegalStateException(
                        "Missing FHIR profile: " + name);
                }

                var profile = context.newJsonParser()
                    .parseResource(StructureDefinition.class, input);

                profiles.addStructureDefinition(profile);

            } catch (IOException exception) {
                throw new IllegalStateException(
                    "Unable to load FHIR profile: " + name,
                    exception);
            }
        }

        var support = new ValidationSupportChain(
            new DefaultProfileValidationSupport(context),
            profiles,
            new CommonCodeSystemsTerminologyService(context),
            new InMemoryTerminologyServerValidationSupport(context),
            new SnapshotGeneratingValidationSupport(context)
        );

        var instanceValidator =
            new FhirInstanceValidator(support);

        validator = context.newValidator();
        validator.registerValidatorModule(instanceValidator);
    }

    public ValidationResult validate(Resource resource) {
        Objects.requireNonNull(resource, "FHIR resource is required");

        return validator.validateWithResult(resource);
    }

    public boolean isValid(Resource resource) {
        return validate(resource).isSuccessful();
    }
}