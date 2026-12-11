package com.workshop.loanservice.api;

import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.datasource.mode=legacy")
class LegacyModeApiTest extends AbstractApiContractTest {

    @Override
    protected boolean exactNumericScale() {
        return true;
    }
}
