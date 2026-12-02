package com.workshop.loanservice.regression;

public record Difference(String path, DifferenceCategory category, String expected, String actual) {
}
