package se.carebridge.telemetry;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrivacySpanExporterTest {

    @Test
    void removesSensitiveUrlAttributes() {

        var source = mock(SpanData.class);

        when(source.getAttributes()).thenReturn(
            Attributes.builder()
                .put("url.query", "name=SyntheticPatient")
                .put("url.full", "http://localhost/fhir/Patient/123")
                .put("url.path", "/fhir/Patient/123")
                .put("http.url", "sensitive")
                .put("http.target", "sensitive")
                .put("http.request.uri", "sensitive")
                .put("http.request.query", "sensitive")
                .build());

        var sanitized = PrivacySpanExporter.sanitize(source);

        assertTrue(sanitized.getAttributes().isEmpty());
        assertEquals(0, sanitized.getTotalAttributeCount());
        assertEquals(7, source.getAttributes().size());
    }

    @Test
    void preservesOperationalAttributes() {

        var source = mock(SpanData.class);

        var attributes = Attributes.builder()
            .put("http.request.method", "GET")
            .put("http.response.status_code", 200L)
            .put("http.route", "/fhir/Patient/{id}")
            .put("messaging.message.id", "synthetic-event")
            .build();

        when(source.getAttributes()).thenReturn(attributes);

        var sanitized = PrivacySpanExporter.sanitize(source);

        assertEquals(attributes, sanitized.getAttributes());
        assertEquals(4, sanitized.getTotalAttributeCount());
    }

    @Test
    void preservesTraceIdentityAndTiming() {

        var source = mock(SpanData.class);

        var context = SpanContext.create(
            "0123456789abcdef0123456789abcdef",
            "0123456789abcdef",
            TraceFlags.getSampled(),
            TraceState.getDefault());

        when(source.getAttributes()).thenReturn(Attributes.empty());
        when(source.getSpanContext()).thenReturn(context);
        when(source.getStartEpochNanos()).thenReturn(100L);
        when(source.getEndEpochNanos()).thenReturn(200L);

        var sanitized = PrivacySpanExporter.sanitize(source);

        assertEquals(context, sanitized.getSpanContext());
        assertEquals(100L, sanitized.getStartEpochNanos());
        assertEquals(200L, sanitized.getEndEpochNanos());
    }

    @Test
    void sanitizesBeforeDelegatingExport() {

        var delegate = mock(SpanExporter.class);
        var source = mock(SpanData.class);

        when(source.getAttributes()).thenReturn(
            Attributes.builder()
                .put("url.query", "late-sensitive-value")
                .put("http.response.status_code", 200L)
                .build());

        when(delegate.export(anyCollection())).thenAnswer(call -> {
            java.util.Collection<SpanData> spans =
                call.getArgument(0);

            assertEquals(1, spans.size());

            var exported = spans.iterator().next();

            assertEquals(1, exported.getAttributes().size());

            assertNull(exported.getAttributes().get(
                io.opentelemetry.api.common.AttributeKey
                    .stringKey("url.query")));

            return CompletableResultCode.ofSuccess();
        });

        var exporter = new PrivacySpanExporter(delegate);

        assertTrue(exporter.export(List.of(source)).isSuccess());

        verify(delegate).export(anyCollection());
    }

    @Test
    void delegatesLifecycleOperations() {

        var delegate = mock(SpanExporter.class);

        when(delegate.flush()).thenReturn(
            CompletableResultCode.ofSuccess());

        when(delegate.shutdown()).thenReturn(
            CompletableResultCode.ofSuccess());

        var exporter = new PrivacySpanExporter(delegate);

        assertTrue(exporter.flush().isSuccess());
        assertTrue(exporter.shutdown().isSuccess());

        verify(delegate).flush();
        verify(delegate).shutdown();
    }
}