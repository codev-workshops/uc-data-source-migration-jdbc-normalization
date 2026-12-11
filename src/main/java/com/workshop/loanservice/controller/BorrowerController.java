package com.workshop.loanservice.controller;

import com.workshop.loanservice.exception.ApiError;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.service.LoanService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Borrowers", description = "Borrowers and their loans")
@RequestMapping("/api/borrowers")
public class BorrowerController {

    private final LoanService loanService;

    public BorrowerController(LoanService loanService) {
        this.loanService = loanService;
    }

    @Operation(summary = "List all borrowers (without loans)")
    @GetMapping
    public List<BorrowerDto> getAllBorrowers() {
        return loanService.getAllBorrowers();
    }

    @Operation(summary = "Get a borrower with their loans")
    @ApiResponse(responseCode = "200", description = "Borrower found")
    @ApiResponse(responseCode = "404", description = "Borrower not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @GetMapping("/{id}")
    public BorrowerDto getBorrower(@PathVariable String id) {
        return loanService.getBorrowerById(id);
    }
}
