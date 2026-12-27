package se.carebridge.fhir;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.annotation.PostConstruct;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.net.URI;

@ApplicationScoped
public class FhirSearchConfiguration {

    @ConfigProperty(name = "carebridge.fhir.base-url")
    String configuredBaseUrl;

    private URI baseUri;

    @PostConstruct
    void initialize() {
        baseUri = validateBaseUrl(configuredBaseUrl);
    }

    public URI baseUri() {
        return baseUri;
    }

    static URI validateBaseUrl(String value) {
        URI uri = URI.create(value);

        if (!uri.isAbsolute()
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || (!"http".equalsIgnoreCase(uri.getScheme())
                    && !"https".equalsIgnoreCase(uri.getScheme()))) {

            throw new IllegalArgumentException(
                "Invalid FHIR base URL");
        }

        String normalized = uri.toASCIIString()
            .replaceAll("/+$", "");

        if (!normalized.endsWith("/fhir")) {
            throw new IllegalArgumentException(
                "FHIR base URL must end with /fhir");
        }

        return URI.create(normalized);
    }
}
