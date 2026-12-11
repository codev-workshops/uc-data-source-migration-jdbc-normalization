package com.workshop.loanservice.migration;

import java.util.List;

/** Result of transforming one legacy row: the modern entity, or the errors that quarantine the row. */
public record Transformed<T>(T entity, List<FieldIssue> errors, List<FieldIssue> warnings) {

    public boolean ok() {
        return errors.isEmpty();
    }
}
