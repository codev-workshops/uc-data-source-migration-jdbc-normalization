package com.workshop.loanservice.migration.parallelrun;

/** Which sides a call runs and which result it returns. Every value is a complete, valid plan. */
public enum MigrationRoute {
    LEGACY_ONLY(true, false, Side.LEGACY),
    BOTH_RETURN_LEGACY(true, true, Side.LEGACY),
    BOTH_RETURN_MODERN(true, true, Side.MODERN),
    MODERN_ONLY(false, true, Side.MODERN);

    public enum Side { LEGACY, MODERN }

    private final boolean callLegacy;
    private final boolean callModern;
    private final Side returns;

    MigrationRoute(boolean callLegacy, boolean callModern, Side returns) {
        this.callLegacy = callLegacy;
        this.callModern = callModern;
        this.returns = returns;
    }

    public boolean callLegacy() { return callLegacy; }
    public boolean callModern() { return callModern; }
    public Side returns() { return returns; }
    public boolean compares() { return callLegacy && callModern; }
}
