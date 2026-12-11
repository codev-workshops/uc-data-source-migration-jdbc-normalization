package com.workshop.loanservice.migration;

/** A problem with one legacy column of one row. */
public record FieldIssue(String field, String rawValue, String message) {
}
