package com.workshop.loanservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private final Datasource datasource = new Datasource();
    private final Migration migration = new Migration();

    public Datasource getDatasource() {
        return datasource;
    }

    public Migration getMigration() {
        return migration;
    }

    public static class Datasource {

        /**
         * legacy | modern | dual-read. Read on every request, so the active provider can be switched
         * without touching data (rollback = set back to legacy).
         */
        private volatile DataSourceMode mode = DataSourceMode.LEGACY;

        public DataSourceMode getMode() {
            return mode;
        }

        public void setMode(DataSourceMode mode) {
            this.mode = mode;
        }
    }

    public static class Migration {

        /** Run legacy→modern migration + reconciliation during startup (before the web server accepts traffic). */
        private boolean runOnStartup = false;

        /** Expose POST /api/admin/migrate. */
        private boolean adminEndpointEnabled = false;

        /** Abort startup when a startup migration's reconciliation does not pass. */
        private boolean failOnReconciliationFailure = true;

        /** HMAC key used to re-hash BORR_SSN_ENCR into borrowers.ssn_hash. Override via environment/secret store. */
        private String ssnHashKey = "dev-only-ssn-hash-key-change-me";

        /** Number of rows per table to field-compare during reconciliation; 0 = all rows. */
        private int spotCheckSampleSize = 0;

        public boolean isRunOnStartup() {
            return runOnStartup;
        }

        public void setRunOnStartup(boolean runOnStartup) {
            this.runOnStartup = runOnStartup;
        }

        public boolean isAdminEndpointEnabled() {
            return adminEndpointEnabled;
        }

        public void setAdminEndpointEnabled(boolean adminEndpointEnabled) {
            this.adminEndpointEnabled = adminEndpointEnabled;
        }

        public boolean isFailOnReconciliationFailure() {
            return failOnReconciliationFailure;
        }

        public void setFailOnReconciliationFailure(boolean failOnReconciliationFailure) {
            this.failOnReconciliationFailure = failOnReconciliationFailure;
        }

        public String getSsnHashKey() {
            return ssnHashKey;
        }

        public void setSsnHashKey(String ssnHashKey) {
            this.ssnHashKey = ssnHashKey;
        }

        public int getSpotCheckSampleSize() {
            return spotCheckSampleSize;
        }

        public void setSpotCheckSampleSize(int spotCheckSampleSize) {
            this.spotCheckSampleSize = spotCheckSampleSize;
        }
    }
}
