package com.truholdem.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Settings under {@code app.*}. A missing or unusable value stops the application at startup.
 */
@Validated
@ConfigurationProperties("app")
public record AppProperties(
        @NotNull URI frontendUrl,
        @NotNull @Valid Jwt jwt,
        @NotNull @Valid Cors cors,
        @NotNull @Valid WebSocket websocket,
        @NotNull @Valid @DefaultValue Security security) {

    /** Smallest key HS256 accepts: 256 bits. */
    public static final int MIN_SECRET_LENGTH = 32;

    public record Jwt(
            @NotNull
            @Size(min = MIN_SECRET_LENGTH,
                    message = "must be at least {min} characters long, set the JWT_SECRET environment variable")
            String secret,
            @NotNull Duration expiration,
            @NotNull Duration refreshExpiration) {

        @Override
        public String toString() {
            return "Jwt[secret=***, expiration=" + expiration + ", refreshExpiration=" + refreshExpiration + "]";
        }
    }

    public record Cors(
            @NotEmpty List<String> allowedOrigins,
            @NotEmpty List<String> allowedMethods,
            @NotEmpty List<String> allowedHeaders,
            @DefaultValue("true") boolean allowCredentials) {
    }

    public record WebSocket(@NotEmpty List<String> allowedOrigins) {
    }

    /**
     * @param prometheusPublic whether {@code /actuator/prometheus} may be scraped without the ADMIN role
     */
    public record Security(@DefaultValue("false") boolean prometheusPublic) {
    }
}
