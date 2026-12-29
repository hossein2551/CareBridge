package se.carebridge.fhir;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.MultivaluedMap;

import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Resource;

import java.net.URI;
import java.util.function.Function;

@ApplicationScoped
public class FhirSearchBundleFactory {

    public <T> Bundle create(
            FhirSearchPage<T> page,
            Function<T, ? extends Resource> converter,
            URI baseUri,
            String resourceType,
            MultivaluedMap<String, String> parameters) {

        var bundle = new Bundle();

        bundle.setType(Bundle.BundleType.SEARCHSET);
        bundle.setTotal(Math.toIntExact(page.total()));

        bundle.addLink()
            .setRelation("self")
            .setUrl(pageUrl(baseUri, resourceType,
                parameters, page.offset(), page.count()));

        bundle.addLink()
            .setRelation("first")
            .setUrl(pageUrl(baseUri, resourceType,
                parameters, 0, page.count()));

        if (page.hasPrevious()) {
            int previousOffset =
                Math.max(0, page.offset() - page.count());

            bundle.addLink()
                .setRelation("previous")
                .setUrl(pageUrl(baseUri, resourceType,
                    parameters, previousOffset, page.count()));
        }

        if (page.hasNext() &&
                (long) page.offset() + page.count() <= 1_000_000) {

            bundle.addLink()
                .setRelation("next")
                .setUrl(pageUrl(baseUri, resourceType,
                    parameters, page.offset() + page.count(),
                    page.count()));
        }

        for (T item : page.items()) {
            Resource resource = converter.apply(item);

            String fullUrl = UriBuilder.fromUri(baseUri)
                .path(resourceType)
                .path(resource.getIdElement().getIdPart())
                .build()
                .toASCIIString();

            bundle.addEntry()
                .setFullUrl(fullUrl)
                .setResource(resource)
                .getSearch()
                .setMode(Bundle.SearchEntryMode.MATCH);
        }

        return bundle;
    }

    private String pageUrl(
            URI baseUri,
            String resourceType,
            MultivaluedMap<String, String> parameters,
            int offset,
            int count) {

        UriBuilder builder = UriBuilder.fromUri(baseUri)
            .path(resourceType);

        parameters.forEach((key, values) -> {
            if (!"_offset".equals(key) &&
                    !"_count".equals(key)) {

                values.forEach(value ->
                    builder.queryParam(key, "{filterValue}")
                        .resolveTemplate("filterValue", value));
            }
        });

        return builder
            .queryParam("_offset", offset)
            .queryParam("_count", count)
            .build()
            .toASCIIString();
    }
}
