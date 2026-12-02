package com.workshop.loanservice.persistence;

import com.workshop.loanservice.entity.Borrower;
import com.workshop.loanservice.entity.BorrowerStatus;
import com.workshop.loanservice.entity.LoanAccount;
import com.workshop.loanservice.entity.LoanProduct;
import com.workshop.loanservice.entity.LoanStatus;
import com.workshop.loanservice.entity.Payment;
import com.workshop.loanservice.entity.PaymentStatus;
import com.workshop.loanservice.entity.PaymentType;
import com.workshop.loanservice.repository.BorrowerRepository;
import com.workshop.loanservice.repository.LoanAccountRepository;
import com.workshop.loanservice.repository.LoanProductRepository;
import com.workshop.loanservice.repository.PaymentRepository;
import com.workshop.loanservice.support.IsolatedDatabaseTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Typed entities, relationships and finders on the {@code MODERN} schema, with Hibernate {@code validate}. */
@SpringBootTest(properties = "app.datasource.modern.ddl-auto=validate")
@Transactional
class ModernPersistenceTest extends IsolatedDatabaseTest {

    @Autowired
    BorrowerRepository borrowers;
    @Autowired
    LoanProductRepository products;
    @Autowired
    LoanAccountRepository loans;
    @Autowired
    PaymentRepository payments;
    @Autowired
    ApplicationContext context;

    @PersistenceContext
    EntityManager entityManager;

    @BeforeEach
    void saveOneLoanWithPayments() {
        Borrower borrower = new Borrower();
        borrower.setExternalId("B-1");
        borrower.setFirstName("James");
        borrower.setLastName("Mitchell");
        borrower.setDateOfBirth(LocalDate.of(1980, 3, 15));
        borrower.setCreditScore(745);
        borrower.setAnnualIncome(new BigDecimal("92500"));
        borrower.setStatus(BorrowerStatus.ACTIVE);
        borrower.setCreatedAt(LocalDate.of(2019, 2, 1).atStartOfDay());
        borrowers.save(borrower);

        LoanProduct product = new LoanProduct();
        product.setCode("30FXD");
        product.setName("30-Year Fixed Rate Mortgage");
        product.setType("FXD");
        product.setTermMonths(360);
        product.setRateType("FIXED");
        product.setActive(true);
        products.save(product);

        LoanAccount loan = new LoanAccount();
        loan.setAccountNumber("LN-1");
        loan.setBorrower(borrower);
        loan.setProduct(product);
        loan.setOriginalAmount(new BigDecimal("285000"));
        loan.setCurrentBalance(new BigDecimal("271432.5"));
        loan.setInterestRate(new BigDecimal("4.75"));
        loan.setTermMonths(360);
        loan.setMonthlyPayment(new BigDecimal("1487.02"));
        loan.setOriginationDate(LocalDate.of(2019, 2, 15));
        loan.setMaturityDate(LocalDate.of(2049, 3, 1));
        loan.setStatus(LoanStatus.ACTIVE);
        loans.save(loan);

        payments.save(payment(loan, "PMT-2024120001", LocalDate.of(2024, 12, 15)));
        payments.save(payment(loan, "PMT-2025010001", LocalDate.of(2025, 1, 15)));
        payments.save(payment(loan, "PMT-2025010002", LocalDate.of(2025, 1, 15)));
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    void hibernateValidatesTheFlywaySchema() {
        LocalContainerEntityManagerFactoryBean factory =
                context.getBean("&entityManagerFactory", LocalContainerEntityManagerFactoryBean.class);
        assertThat(factory.getJpaPropertyMap()).containsEntry("hibernate.hbm2ddl.auto", "validate");
    }

    @Test
    void valuesComeBackTyped() {
        Borrower borrower = borrowers.findByExternalId("B-1").orElseThrow();
        assertThat(borrower.getDateOfBirth()).isEqualTo(LocalDate.of(1980, 3, 15));
        assertThat(borrower.getCreditScore()).isEqualTo(745);
        assertThat(borrower.getAnnualIncome()).isEqualTo(new BigDecimal("92500.00"));
        assertThat(borrower.getStatus()).isEqualTo(BorrowerStatus.ACTIVE);
        assertThat(borrower.getCreatedAt()).isEqualTo(LocalDateTime.of(2019, 2, 1, 0, 0));

        LoanAccount loan = loans.findByAccountNumber("LN-1").orElseThrow();
        assertThat(loan.getOriginalAmount()).isEqualTo(new BigDecimal("285000.00"));
        assertThat(loan.getCurrentBalance()).isEqualTo(new BigDecimal("271432.50"));
        assertThat(loan.getInterestRate()).isEqualTo(new BigDecimal("4.750"));
        assertThat(products.findByCode("30FXD").orElseThrow().getActive()).isTrue();
    }

    @Test
    void findersLoadRelatedRowsInTheSameQuery() {
        LoanAccount loan = loans.findByAccountNumber("LN-1").orElseThrow();
        assertThat(Hibernate.isInitialized(loan.getBorrower())).isTrue();
        assertThat(Hibernate.isInitialized(loan.getProduct())).isTrue();
        assertThat(loan.getBorrower().getExternalId()).isEqualTo("B-1");
        assertThat(loan.getProduct().getCode()).isEqualTo("30FXD");

        assertThat(loans.findAll()).allSatisfy(l -> assertThat(Hibernate.isInitialized(l.getBorrower())).isTrue());
        assertThat(loans.findByBorrowerExternalIdOrderByIdAsc("B-1")).extracting(LoanAccount::getAccountNumber).containsExactly("LN-1");
        assertThat(borrowers.findByExternalId("B-1").orElseThrow().getLoanAccounts()).hasSize(1);
        assertThat(payments.findByPaymentId("PMT-2025010001").orElseThrow().getLoanAccount().getAccountNumber())
                .isEqualTo("LN-1");
    }

    @Test
    void paymentsByLoanAreNewestFirstByRealDate() {
        List<Payment> history = payments.findByLoanAccountAccountNumberOrderByPaymentDateDescPaymentIdDesc("LN-1");
        assertThat(history).extracting(Payment::getPaymentId)
                .containsExactly("PMT-2025010002", "PMT-2025010001", "PMT-2024120001");
        assertThat(payments.findByLoanAccountAccountNumberOrderByPaymentDateDescPaymentIdDesc("LN-NONE")).isEmpty();
    }

    @Test
    void equalityUsesTheNaturalKey() {
        Borrower copy = new Borrower();
        copy.setExternalId("B-1");
        assertThat(borrowers.findByExternalId("B-1").orElseThrow()).isEqualTo(copy).hasSameHashCodeAs(copy);
        assertThat(new Borrower()).isNotEqualTo(new Borrower());
    }

    @Test
    void naturalKeysAreUnique() {
        Borrower duplicate = new Borrower();
        duplicate.setExternalId("B-1");
        duplicate.setFirstName("X");
        duplicate.setLastName("Y");
        assertThatThrownBy(() -> borrowers.saveAndFlush(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private static Payment payment(LoanAccount loan, String paymentId, LocalDate date) {
        Payment payment = new Payment();
        payment.setLoanAccount(loan);
        payment.setPaymentId(paymentId);
        payment.setPaymentDate(date);
        payment.setTotalAmount(new BigDecimal("1487.02"));
        payment.setType(PaymentType.REGULAR);
        payment.setStatus(PaymentStatus.POSTED);
        return payment;
    }
}
