package com.workshop.loanservice.regression;

import org.junit.jupiter.api.BeforeAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;

/**
 * The same 20 golden cases in {@code mode=modern}, on the migrated seed data: exact except ID1 and ID2.
 * The data comes from {@code golden/modern-seed-data.sql}, which {@code ModernSeedFixtureIT} proves equals the
 * {@code --migrate} output, so this test needs no migration code and survives its removal.
 */
@TestPropertySource(properties = {"app.loan-service.mode=modern", "app.loan-service.fail-on-empty-modern=false"})
class ModernApiRegressionIT extends ApiRegressionIT {

    @Autowired
    DataSource modernDataSource;

    @BeforeAll
    void loadMigratedSeed() {
        new ResourceDatabasePopulator(new ClassPathResource("golden/modern-seed-data.sql")).execute(modernDataSource);
    }

    @Override
    protected String strictness() {
        return "approved";
    }

    @Override
    protected String label() {
        return LABEL + "-modern";
    }
}
