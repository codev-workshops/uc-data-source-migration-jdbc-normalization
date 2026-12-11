package com.workshop.loanservice.exception;

import io.swagger.v3.oas.annotations.media.Schema;

/** Error body for every non-2xx response: same shape as Spring's default, plus a message. */
@Schema(description = "Consistent error response body")
public record ApiError(
        @Schema(example = "2026-01-01T12:00:00Z") String timestamp,
        @Schema(example = "404") int status,
        @Schema(example = "Not Found") String error,
        @Schema(example = "Loan not found: LN-0000-00000") String message,
        @Schema(example = "/api/loans/LN-0000-00000") String path) {
}
