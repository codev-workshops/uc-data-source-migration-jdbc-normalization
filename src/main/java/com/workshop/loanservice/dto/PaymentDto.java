package com.workshop.loanservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** Payment DTO for API responses. */
@Schema(description = "Loan payment transaction record")
public class PaymentDto {

  @Schema(description = "Unique payment sequence identifier", example = "PMT-202501-001")
  private String paymentId;

  @Schema(description = "Associated loan account number", example = "LN-100234")
  private String loanAccountNumber;

  @Schema(description = "Date the payment was recorded", example = "2025-01-01")
  private String paymentDate;

  @Schema(description = "Total payment amount", example = "1848.51")
  private BigDecimal totalAmount;

  @Schema(description = "Portion applied to principal", example = "485.20")
  private BigDecimal principalAmount;

  @Schema(description = "Portion applied to interest", example = "1120.31")
  private BigDecimal interestAmount;

  @Schema(description = "Portion applied to escrow", example = "243.00")
  private BigDecimal escrowAmount;

  @Schema(description = "Late fee assessed, if any", example = "0.00")
  private BigDecimal lateFee;

  @Schema(description = "Payment classification type", example = "SCHEDULED")
  private String type;

  @Schema(description = "Processing status of the payment", example = "POSTED")
  private String status;

  public String getPaymentId() {
    return paymentId;
  }

  public void setPaymentId(String paymentId) {
    this.paymentId = paymentId;
  }

  public String getLoanAccountNumber() {
    return loanAccountNumber;
  }

  public void setLoanAccountNumber(String loanAccountNumber) {
    this.loanAccountNumber = loanAccountNumber;
  }

  public String getPaymentDate() {
    return paymentDate;
  }

  public void setPaymentDate(String paymentDate) {
    this.paymentDate = paymentDate;
  }

  public BigDecimal getTotalAmount() {
    return totalAmount;
  }

  public void setTotalAmount(BigDecimal totalAmount) {
    this.totalAmount = totalAmount;
  }

  public BigDecimal getPrincipalAmount() {
    return principalAmount;
  }

  public void setPrincipalAmount(BigDecimal principalAmount) {
    this.principalAmount = principalAmount;
  }

  public BigDecimal getInterestAmount() {
    return interestAmount;
  }

  public void setInterestAmount(BigDecimal interestAmount) {
    this.interestAmount = interestAmount;
  }

  public BigDecimal getEscrowAmount() {
    return escrowAmount;
  }

  public void setEscrowAmount(BigDecimal escrowAmount) {
    this.escrowAmount = escrowAmount;
  }

  public BigDecimal getLateFee() {
    return lateFee;
  }

  public void setLateFee(BigDecimal lateFee) {
    this.lateFee = lateFee;
  }

  public String getType() {
    return type;
  }

  public void setType(String type) {
    this.type = type;
  }

  public String getStatus() {
    return status;
  }

  public void setStatus(String status) {
    this.status = status;
  }
}
