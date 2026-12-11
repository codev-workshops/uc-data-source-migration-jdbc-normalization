package com.workshop.loanservice.exception;

import com.workshop.loanservice.migration.MigrationInProgressException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler =
            new GlobalExceptionHandler(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/loans/X");

    @Test
    void notFound() {
        ResponseEntity<ApiError> response = handler.notFound(new ResourceNotFoundException("Loan", "X"), request);
        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody()).isEqualTo(
                new ApiError("2026-01-01T00:00:00Z", 404, "Not Found", "Loan not found: X", "/api/loans/X"));
    }

    @Test
    void methodNotAllowedKeepsAllowHeader() {
        ResponseEntity<ApiError> response = handler.methodNotAllowed(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET")), request);
        assertThat(response.getStatusCode().value()).isEqualTo(405);
        assertThat(response.getHeaders().getAllow()).containsExactly(HttpMethod.GET);
        assertThat(response.getBody().status()).isEqualTo(405);
    }

    @Test
    void migrationInProgressIsConflict() {
        ResponseEntity<ApiError> response = handler.migrationInProgress(new MigrationInProgressException(), request);
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().error()).isEqualTo("Conflict");
    }

    @Test
    void unexpectedErrorsDoNotLeakDetails() {
        ResponseEntity<ApiError> response = handler.unexpected(new IllegalStateException("db password=secret"), request);
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().message()).isEqualTo("Unexpected error");
    }
}
