package se.carebridge.fhir;

import java.util.List;

public record FhirSearchPage<T>(
        List<T> items,
        long total,
        int offset,
        int count) {

    public FhirSearchPage {
        items = List.copyOf(items);

        if (total < 0 || offset < 0 ||
                count < 1 || count > 100 ||
                items.size() > count) {
            throw new IllegalArgumentException(
                "Invalid FHIR search page");
        }
    }

    public boolean hasNext() {
        return (long) offset + items.size() < total
            && !items.isEmpty();
    }

    public boolean hasPrevious() {
        return offset > 0;
    }
}
