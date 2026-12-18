package com.workshop.loanservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** Summary DTO for loan listing. */
@Schema(description = "Summary representation of a loan account")
public class LoanSummaryDto {

  @Schema(description = "Unique loan account number", example = "LN-100234")
  private String loanAccountNumber;

  @Schema(description = "Full name of the primary borrower", example = "Jane Doe")
  private String borrowerName;

  @Schema(
      description = "Human-readable description of the loan product",
      example = "30-Year Fixed Conventional Mortgage")
  private String productDescription;

  @Schema(description = "Original principal amount borrowed", example = "285000.00")
  private BigDecimal originalAmount;

  @Schema(description = "Current remaining principal balance", example = "242500.50")
  private BigDecimal currentBalance;

  @Schema(description = "Annual interest rate percentage", example = "6.75")
  private BigDecimal interestRate;

  @Schema(description = "Scheduled monthly payment amount", example = "1848.51")
  private BigDecimal monthlyPayment;

  @Schema(description = "Current loan account status", example = "ACTIVE")
  private String status;

  @Schema(description = "Date the loan was originated", example = "2021-06-15")
  private String originationDate;

  @Schema(
      description = "Full street address of the collateral property",
      example = "742 Evergreen Terrace, Springfield, IL 62704")
  private String propertyAddress;

  @Schema(
      description = "Classification of the collateral property",
      example = "Single Family Residence")
  private String propertyType;

  public String getLoanAccountNumber() {
    return loanAccountNumber;
  }

  public void setLoanAccountNumber(String loanAccountNumber) {
    this.loanAccountNumber = loanAccountNumber;
  }

  public String getBorrowerName() {
    return borrowerName;
  }

  public void setBorrowerName(String borrowerName) {
    this.borrowerName = borrowerName;
  }

  public String getProductDescription() {
    return productDescription;
  }

  public void setProductDescription(String productDescription) {
    this.productDescription = productDescription;
  }

  public BigDecimal getOriginalAmount() {
    return originalAmount;
  }

  public void setOriginalAmount(BigDecimal originalAmount) {
    this.originalAmount = originalAmount;
  }

  public BigDecimal getCurrentBalance() {
    return currentBalance;
  }

  public void setCurrentBalance(BigDecimal currentBalance) {
    this.currentBalance = currentBalance;
  }

  public BigDecimal getInterestRate() {
    return interestRate;
  }

  public void setInterestRate(BigDecimal interestRate) {
    this.interestRate = interestRate;
  }

  public BigDecimal getMonthlyPayment() {
    return monthlyPayment;
  }

  public void setMonthlyPayment(BigDecimal monthlyPayment) {
    this.monthlyPayment = monthlyPayment;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }

  public String getOriginationDate() {
    return originationDate;
  }

  public void setOriginationDate(String originationDate) {
    this.originationDate = originationDate;
  }

  public String getPropertyAddress() {
    return propertyAddress;
  }

  public void setPropertyAddress(String propertyAddress) {
    this.propertyAddress = propertyAddress;
  }

  public String getPropertyType() {
    return propertyType;
  }

  public void setPropertyType(String propertyType) {
    this.propertyType = propertyType;
  }
}
