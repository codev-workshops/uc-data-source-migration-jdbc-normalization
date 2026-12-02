package com.workshop.loanservice.migration.parallelrun;

/** Stage 1 (section 4.8): LEGACY_ONLY. */
class Stage1LegacyOnlyIT extends DiscrepancyGateIT {

    @Override
    MigrationRoute route() {
        return MigrationRoute.LEGACY_ONLY;
    }

    @Override
    String stage() {
        return "stage1";
    }
}
