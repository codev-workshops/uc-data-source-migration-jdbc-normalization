package com.workshop.loanservice.migration.parallelrun;

/** Stage 3 (section 4.8): BOTH_RETURN_MODERN. */
class Stage3BothReturnModernIT extends DiscrepancyGateIT {

    @Override
    MigrationRoute route() {
        return MigrationRoute.BOTH_RETURN_MODERN;
    }

    @Override
    String stage() {
        return "stage3";
    }
}
