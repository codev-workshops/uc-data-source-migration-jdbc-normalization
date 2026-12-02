package com.workshop.loanservice.migration.utility;

import java.util.List;

/**
 * A legacy row that was not migrated. {@code change} is {@code REJECTED}, {@code CHILD_OF_REJECTED} or
 * {@code DUPLICATE_SKIPPED}; {@code category} and {@code approver} come from the approved-rejections file (R4).
 */
public record Rejection(String table, String legacyKey, String change, List<String> reasons, boolean operational,
                        String category, String approver) {

    public boolean approved() {
        return category != null && approver != null;
    }
}
