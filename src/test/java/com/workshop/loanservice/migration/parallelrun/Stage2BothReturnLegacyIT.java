package com.workshop.loanservice.migration.parallelrun;

/** Stage 2 (section 4.8): BOTH_RETURN_LEGACY. */
class Stage2BothReturnLegacyIT extends DiscrepancyGateIT {

    @Override
    MigrationRoute route() {
        return MigrationRoute.BOTH_RETURN_LEGACY;
    }

    @Override
    String stage() {
        return "stage2";
    }
}
