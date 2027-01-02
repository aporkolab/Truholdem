package com.truholdem.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The body of every error this API returns.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ErrorResponse(
        Instant timestamp,
        @Schema(example = "409") int status,
        @Schema(example = "Conflict") String error,
        @Schema(example = "It is not your turn") String message,
        @Schema(example = "/api/v1/poker/game/start") String path,
        @Schema(description = "Identifies the request in the server log") String correlationId,
        @Schema(description = "Machine readable reason of a game rule violation") String errorCode,
        @Schema(description = "Details of a game rule violation") Map<String, Object> context,
        @Schema(description = "The invalid fields of the request") List<FieldError> fieldErrors) {

    public record FieldError(String field, String message) {
    }
}
