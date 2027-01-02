package com.truholdem.config;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Tracer of the game. The OpenTelemetry starter builds the SDK from the standard
 * {@code otel.*} settings and instruments the HTTP requests and the database calls.
 */
@Configuration
@ConditionalOnProperty(name = "otel.sdk.disabled", havingValue = "false", matchIfMissing = true)
public class ObservabilityConfig {

    @Bean
    public Tracer gameTracing(OpenTelemetry openTelemetry) {
        return openTelemetry.getTracer("com.truholdem.game");
    }
}
