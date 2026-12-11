package com.workshop.loanservice.api;

import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"app.datasource.mode=modern", "app.migration.run-on-startup=true"})
class ModernModeApiTest extends AbstractApiContractTest {

    @Override
    protected boolean exactNumericScale() {
        return false;
    }
}
