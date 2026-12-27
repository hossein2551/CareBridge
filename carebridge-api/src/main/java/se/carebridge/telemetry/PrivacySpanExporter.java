package se.carebridge.telemetry;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.util.Collection;
import java.util.Set;

public final class PrivacySpanExporter implements SpanExporter {

    private static final Set<String> SENSITIVE_ATTRIBUTES = Set.of(
        "url.query",
        "url.full",
        "url.path",
        "http.url",
        "http.target",
        "http.request.uri",
        "http.request.query"
    );

    private final SpanExporter delegate;

    public PrivacySpanExporter(SpanExporter delegate) {
        this.delegate = delegate;
    }

    static SpanData sanitize(SpanData source) {

        var builder = Attributes.builder();

        source.getAttributes().forEach((key, value) -> {
            if (!SENSITIVE_ATTRIBUTES.contains(key.getKey())) {
                copyAttribute(builder, key, value);
            }
        });

        var attributes = builder.build();

        return new DelegatingSpanData(source) {
            @Override
            public Attributes getAttributes() {
                return attributes;
            }

            @Override
            public int getTotalAttributeCount() {
                return attributes.size();
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> void copyAttribute(
            io.opentelemetry.api.common.AttributesBuilder builder,
            io.opentelemetry.api.common.AttributeKey<T> key,
            Object value) {

        builder.put(key, (T) value);
    }

    @Override
    public CompletableResultCode export(Collection<SpanData> spans) {
        return delegate.export(
            spans.stream().map(PrivacySpanExporter::sanitize).toList());
    }

    @Override
    public CompletableResultCode flush() {
        return delegate.flush();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }
}