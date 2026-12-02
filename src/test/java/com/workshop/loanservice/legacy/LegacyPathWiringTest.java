package com.workshop.loanservice.legacy;

import com.workshop.loanservice.LoanServiceApplication;
import com.workshop.loanservice.controller.BorrowerController;
import com.workshop.loanservice.controller.LoanController;
import com.workshop.loanservice.legacy.service.LegacyLoanServiceAdapter;
import com.workshop.loanservice.legacy.service.LoanService;
import com.workshop.loanservice.service.LoanOperations;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@code mode=legacy}: controllers -> adapter -> the one original {@link LoanService}. */
@SpringBootTest(properties = "app.loan-service.mode=legacy")
class LegacyPathWiringTest extends IsolatedDatabaseTest {

    @Autowired
    ApplicationContext context;

    @Test
    void legacyModeWiresControllersThroughAdapterToOriginalService() {
        assertThat(context.getBeansOfType(LoanOperations.class)).hasSize(1);
        assertThat(context.getBeansOfType(LoanService.class)).hasSize(1);

        LoanOperations operations = context.getBean(LoanOperations.class);
        assertThat(operations).isExactlyInstanceOf(LegacyLoanServiceAdapter.class);
        assertThat(ReflectionTestUtils.getField(operations, "delegate")).isSameAs(context.getBean(LoanService.class));

        assertThat(ReflectionTestUtils.getField(context.getBean(LoanController.class), "loanService")).isSameAs(operations);
        assertThat(ReflectionTestUtils.getField(context.getBean(BorrowerController.class), "loanService")).isSameAs(operations);
    }

    @Test
    void unknownModeFailsStartup() {
        SpringApplicationBuilder app = new SpringApplicationBuilder(LoanServiceApplication.class)
                .web(WebApplicationType.NONE);

        assertThatThrownBy(() -> app.run("--app.loan-service.mode=bogus",
                "--spring.datasource.url=jdbc:h2:mem:mode-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"))
                .hasStackTraceContaining("app.loan-service.mode")
                .hasStackTraceContaining("bogus");
    }
}
