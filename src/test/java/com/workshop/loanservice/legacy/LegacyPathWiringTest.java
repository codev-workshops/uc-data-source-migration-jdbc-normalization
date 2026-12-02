package com.workshop.loanservice.legacy;

import com.workshop.loanservice.LoanServiceApplication;
import com.workshop.loanservice.controller.BorrowerController;
import com.workshop.loanservice.controller.LoanController;
import com.workshop.loanservice.legacy.config.LegacySeedInitializer;
import com.workshop.loanservice.legacy.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.legacy.service.LegacyLoanServiceAdapter;
import com.workshop.loanservice.legacy.service.LoanService;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.service.LoanOperations;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.metamodel.EntityType;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code mode=legacy}: controllers -> adapter -> the one original {@link LoanService} -> legacy repositories
 * on the legacy persistence unit and the {@code LEGACY} schema.
 */
@SpringBootTest(properties = "app.loan-service.mode=legacy")
class LegacyPathWiringTest extends IsolatedDatabaseTest {

    @Autowired
    ApplicationContext context;

    @Autowired
    @Qualifier("legacyEntityManagerFactory")
    EntityManagerFactory legacyEntityManagerFactory;

    @Autowired
    @Qualifier("entityManagerFactory")
    EntityManagerFactory modernEntityManagerFactory;

    @Autowired
    LegacyBorrowerRepository legacyBorrowerRepository;

    @Autowired
    BorrowerRepository borrowerRepository;

    @Test
    void legacyRepositoriesReadTheLegacySchemaThroughTheLegacyUnit() {
        assertThat(legacyEntityManagerFactory.getProperties()).containsEntry("hibernate.default_schema", "LEGACY");
        assertThat(modernEntityManagerFactory.getProperties()).containsEntry("hibernate.default_schema", "MODERN");
        assertThat(entityNames(legacyEntityManagerFactory))
                .containsExactlyInAnyOrder("LegacyBorrower", "LegacyLoanProduct", "LegacyLoanAccount", "LegacyPayment");
        assertThat(entityNames(modernEntityManagerFactory))
                .containsExactlyInAnyOrder("Borrower", "LoanProduct", "LoanAccount", "Payment");

        assertThat(((HikariDataSource) context.getBean("legacyDataSource", DataSource.class)).getJdbcUrl())
                .contains("SET SCHEMA LEGACY");
        assertThat(((HikariDataSource) context.getBean("dataSource", DataSource.class)).getJdbcUrl())
                .contains("SET SCHEMA MODERN");

        assertThat(legacyBorrowerRepository.count()).isEqualTo(5);
        assertThat(borrowerRepository.count()).isZero();
    }

    @Test
    void legacySeedRunsOnlyWhileTheLegacySchemaIsEmpty() {
        assertThat(context.getBean(LegacySeedInitializer.class).initializeDatabase()).isFalse();
        assertThat(legacyBorrowerRepository.count()).isEqualTo(5);
    }

    @Test
    void openInViewUsesThePrimaryModernUnit() {
        assertThat(context.getBean(OpenEntityManagerInViewInterceptor.class).getEntityManagerFactory())
                .isSameAs(modernEntityManagerFactory);
    }

    private static List<String> entityNames(EntityManagerFactory factory) {
        return factory.getMetamodel().getEntities().stream().map(EntityType::getName).toList();
    }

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
        String name = "mode-" + UUID.randomUUID();

        assertThatThrownBy(() -> app.run("--app.loan-service.mode=bogus",
                "--spring.datasource.url=" + IsolatedDatabaseTest.url(name, "MODERN"),
                "--app.datasource.legacy.url=" + IsolatedDatabaseTest.url(name, "LEGACY")))
                .hasStackTraceContaining("app.loan-service.mode")
                .hasStackTraceContaining("bogus");
    }
}
