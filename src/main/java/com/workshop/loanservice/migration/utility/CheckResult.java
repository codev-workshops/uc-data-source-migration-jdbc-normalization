package com.workshop.loanservice.migration.utility;

import java.util.List;

/** Result of one integrity or stop check; {@code failures} lists the offending records. */
public record CheckResult(String id, String description, boolean passed, List<String> failures) {

    public static CheckResult of(String id, String description, List<String> failures) {
        return new CheckResult(id, description, failures.isEmpty(), List.copyOf(failures));
    }
}
