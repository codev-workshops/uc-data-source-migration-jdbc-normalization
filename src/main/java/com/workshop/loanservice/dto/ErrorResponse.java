package com.workshop.loanservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

@Schema(description = "Standard error response returned when a request fails")
public class ErrorResponse {

  @Schema(description = "UTC timestamp when the error occurred", example = "2026-01-15T10:30:00Z")
  private Instant timestamp;

  @Schema(description = "HTTP status code", example = "404")
  private int status;

  @Schema(description = "HTTP status reason phrase", example = "Not Found")
  private String error;

  @Schema(description = "Detailed error message", example = "Loan not found: LN-999999")
  private String message;

  @Schema(description = "Request path that produced the error", example = "/api/loans/LN-999999")
  private String path;

  public ErrorResponse() {}

  public ErrorResponse(Instant timestamp, int status, String error, String message, String path) {
    this.timestamp = timestamp;
    this.status = status;
    this.error = error;
    this.message = message;
    this.path = path;
  }

  public Instant getTimestamp() {
    return timestamp;
  }

  public void setTimestamp(Instant timestamp) {
    this.timestamp = timestamp;
  }

  public int getStatus() {
    return status;
  }

  public void setStatus(int status) {
    this.status = status;
  }

  public String getError() {
    return error;
  }

  public void setError(String error) {
    this.error = error;
  }

  public String getMessage() {
    return message;
  }

  public void setMessage(String message) {
    this.message = message;
  }

  public String getPath() {
    return path;
  }

  public void setPath(String path) {
    this.path = path;
  }
}
