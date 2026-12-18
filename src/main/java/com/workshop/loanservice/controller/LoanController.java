package com.workshop.loanservice.controller;

import com.workshop.loanservice.dto.ErrorResponse;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.service.LoanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/loans")
@Tag(name = "Loans", description = "Loan account inquiry operations")
public class LoanController {

  private final LoanService loanService;

  public LoanController(LoanService loanService) {
    this.loanService = loanService;
  }

  @Operation(
      summary = "List all loan accounts",
      description = "Returns summary details for all legacy loan accounts.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Successfully retrieved list of loan accounts",
            content =
                @Content(
                    mediaType = "application/json",
                    array = @ArraySchema(schema = @Schema(implementation = LoanSummaryDto.class))))
      })
  @GetMapping
  public List<LoanSummaryDto> getAllLoans() {
    return loanService.getAllLoans();
  }

  @Operation(
      summary = "Get loan account by ID",
      description =
          "Returns summary details for a single loan account identified by its account number.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Loan account found",
            content =
                @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = LoanSummaryDto.class))),
        @ApiResponse(
            responseCode = "404",
            description = "Loan account not found",
            content =
                @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = ErrorResponse.class)))
      })
  @GetMapping("/{id}")
  public LoanSummaryDto getLoan(
      @Parameter(description = "Loan account number", example = "LN-100234", required = true)
          @PathVariable
          String id) {
    return loanService.getLoanById(id);
  }

  @Operation(
      summary = "List payments for a loan account",
      description =
          "Returns payment history ordered by payment date descending for the specified loan"
              + " account.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Successfully retrieved payment history for the loan account",
            content =
                @Content(
                    mediaType = "application/json",
                    array = @ArraySchema(schema = @Schema(implementation = PaymentDto.class)))),
        @ApiResponse(
            responseCode = "404",
            description = "Loan account not found",
            content =
                @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = ErrorResponse.class)))
      })
  @GetMapping("/{loanId}/payments")
  public List<PaymentDto> getPayments(
      @Parameter(description = "Loan account number", example = "LN-100234", required = true)
          @PathVariable
          String loanId) {
    return loanService.getPaymentsByLoan(loanId);
  }
}
