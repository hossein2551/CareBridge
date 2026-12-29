package se.carebridge.telemetry;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class SensitiveUrlSpanProcessor implements SpanProcessor {

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {

        redact(span, "url.query");
        redact(span, "url.full");
        redact(span, "http.url");
        redact(span, "http.target");
        redact(span, "url.path");
    }

    private void redact(ReadWriteSpan span, String name) {

        var key = AttributeKey.stringKey(name);

        if (span.getAttribute(key) != null) {
            span.setAttribute(key, "[REDACTED]");
        }
    }

    @Override
    public boolean isStartRequired() {
        return true;
    }

    @Override
    public void onEnd(ReadableSpan span) {
    }

    @Override
    public boolean isEndRequired() {
        return false;
    }
}