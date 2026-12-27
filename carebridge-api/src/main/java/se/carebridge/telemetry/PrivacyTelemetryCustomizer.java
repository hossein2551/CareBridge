package se.carebridge.telemetry;

import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;

public final class PrivacyTelemetryCustomizer
        implements AutoConfigurationCustomizerProvider {

    @Override
    public void customize(AutoConfigurationCustomizer customizer) {

        customizer.addSpanExporterCustomizer(
            (exporter, config) -> new PrivacySpanExporter(exporter));
    }
}