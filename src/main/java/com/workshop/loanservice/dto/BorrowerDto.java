package com.workshop.loanservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Clean DTO for API responses. The service layer translates legacy string fields into proper types.
 */
@Schema(description = "Borrower profile details and associated loan accounts")
public class BorrowerDto {

  @Schema(description = "Unique borrower identifier", example = "BRW-001")
  private String id;

  @Schema(description = "Borrower's full name", example = "Jane M. Doe")
  private String fullName;

  @Schema(description = "Borrower's email address", example = "jane.doe@example.com")
  private String email;

  @Schema(description = "Borrower's primary phone number", example = "555-014-8920")
  private String phone;

  @Schema(description = "City of residence", example = "Springfield")
  private String city;

  @Schema(description = "Two-letter US state code", example = "IL")
  private String state;

  @Schema(description = "Borrower's credit score", example = "742")
  private Integer creditScore;

  @Schema(description = "Borrower's current employment status", example = "EMPLOYED")
  private String employmentStatus;

  @Schema(description = "List of loan accounts associated with this borrower")
  private List<LoanSummaryDto> loans;

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getFullName() {
    return fullName;
  }

  public void setFullName(String fullName) {
    this.fullName = fullName;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public String getPhone() {
    return phone;
  }

  public void setPhone(String phone) {
    this.phone = phone;
  }

  public String getCity() {
    return city;
  }

  public void setCity(String city) {
    this.city = city;
  }

  public String getState() {
    return state;
  }

  public void setState(String state) {
    this.state = state;
  }

  public Integer getCreditScore() {
    return creditScore;
  }

  public void setCreditScore(Integer creditScore) {
    this.creditScore = creditScore;
  }

  public String getEmploymentStatus() {
    return employmentStatus;
  }

  public void setEmploymentStatus(String employmentStatus) {
    this.employmentStatus = employmentStatus;
  }

  public List<LoanSummaryDto> getLoans() {
    return loans;
  }

  public void setLoans(List<LoanSummaryDto> loans) {
    this.loans = loans;
  }
}
