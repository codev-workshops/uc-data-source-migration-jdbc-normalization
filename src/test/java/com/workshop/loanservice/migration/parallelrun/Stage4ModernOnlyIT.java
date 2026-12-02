package com.workshop.loanservice.migration.parallelrun;

/** Stage 4 (section 4.8): MODERN_ONLY. */
class Stage4ModernOnlyIT extends DiscrepancyGateIT {

    @Override
    MigrationRoute route() {
        return MigrationRoute.MODERN_ONLY;
    }

    @Override
    String stage() {
        return "stage4";
    }
}
