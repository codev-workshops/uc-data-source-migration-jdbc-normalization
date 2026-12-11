package com.workshop.loanservice.migration;

public record ReconciliationCheck(String checkName, String entityName, String legacyValue, String modernValue,
                                  boolean passed, String details) {
}
