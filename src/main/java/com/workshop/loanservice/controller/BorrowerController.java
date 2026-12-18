package com.workshop.loanservice.controller;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.ErrorResponse;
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
@RequestMapping("/api/borrowers")
@Tag(name = "Borrowers", description = "Borrower profile inquiry operations")
public class BorrowerController {

  private final LoanService loanService;

  public BorrowerController(LoanService loanService) {
    this.loanService = loanService;
  }

  @Operation(
      summary = "List all borrowers",
      description = "Returns profile summaries for all borrowers.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Successfully retrieved list of borrowers",
            content =
                @Content(
                    mediaType = "application/json",
                    array = @ArraySchema(schema = @Schema(implementation = BorrowerDto.class))))
      })
  @GetMapping
  public List<BorrowerDto> getAllBorrowers() {
    return loanService.getAllBorrowers();
  }

  @Operation(
      summary = "Get borrower by ID",
      description = "Returns profile details and associated loan accounts for a single borrower.")
  @ApiResponses(
      value = {
        @ApiResponse(
            responseCode = "200",
            description = "Borrower found",
            content =
                @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = BorrowerDto.class))),
        @ApiResponse(
            responseCode = "404",
            description = "Borrower not found",
            content =
                @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = ErrorResponse.class)))
      })
  @GetMapping("/{id}")
  public BorrowerDto getBorrower(
      @Parameter(description = "Unique borrower identifier", example = "BRW-001", required = true)
          @PathVariable
          String id) {
    return loanService.getBorrowerById(id);
  }
}
