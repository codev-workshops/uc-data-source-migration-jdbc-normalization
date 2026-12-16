package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:testdb-${random.uuid};DB_CLOSE_DELAY=-1")
class LoanServiceTest {

    @Autowired
    private LoanService loanService;

    @Test
    void getAllLoansReturnsFiveTypedSummaries() {
        List<LoanSummaryDto> loans = loanService.getAllLoans();
        assertThat(loans).hasSize(5);
        assertThat(loans).extracting(LoanSummaryDto::getLoanAccountNumber)
                .containsExactlyInAnyOrder(
                        "LN-2019-00142",
                        "LN-2020-00398",
                        "LN-2018-00089",
                        "LN-2021-00567",
                        "LN-2017-00034");
    }

    @Test
    void getLoanByIdReturnsTypedValuesAndExpandedCodes() {
        LoanSummaryDto loan = loanService.getLoanById("LN-2019-00142");

        assertThat(loan.getLoanAccountNumber()).isEqualTo("LN-2019-00142");
        assertThat(loan.getBorrowerName()).isEqualTo("James Mitchell");
        assertThat(loan.getProductDescription()).isEqualTo("30-Year Fixed Rate Mortgage");
        assertThat(loan.getOriginalAmount()).isEqualTo(new BigDecimal("285000.00"));
        assertThat(loan.getCurrentBalance()).isEqualTo(new BigDecimal("271432.56"));
        assertThat(loan.getInterestRate()).isEqualTo(new BigDecimal("4.750"));
        assertThat(loan.getMonthlyPayment()).isEqualTo(new BigDecimal("1487.02"));
        assertThat(loan.getStatus()).isEqualTo("Active");
        assertThat(loan.getOriginationDate()).isEqualTo("02/15/2019");
        assertThat(loan.getPropertyAddress()).isEqualTo("742 Elm Street, Springfield, IL 62701");
        assertThat(loan.getPropertyType()).isEqualTo("Single Family Residence");
    }

    @Test
    void getLoanByIdExpandsCondominiumAndTownhousePropertyTypes() {
        LoanSummaryDto condo = loanService.getLoanById("LN-2020-00398");
        assertThat(condo.getPropertyType()).isEqualTo("Condominium");
        assertThat(condo.getProductDescription()).isEqualTo("15-Year Fixed Rate Mortgage");
        assertThat(condo.getOriginalAmount()).isEqualTo(new BigDecimal("420000.00"));
        assertThat(condo.getInterestRate()).isEqualTo(new BigDecimal("3.125"));

        LoanSummaryDto townhouse = loanService.getLoanById("LN-2021-00567");
        assertThat(townhouse.getPropertyType()).isEqualTo("Townhouse");
        assertThat(townhouse.getOriginalAmount()).isEqualTo(new BigDecimal("525000.00"));
    }

    @Test
    void getLoanByIdThrowsNotFoundForUnknownId() {
        assertThatThrownBy(() -> loanService.getLoanById("LN-9999-00000"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("LN-9999-00000");
    }

    @Test
    void getAllBorrowersHandlesMiddleInitialAndNullMiddleInitial() {
        List<BorrowerDto> borrowers = loanService.getAllBorrowers();
        assertThat(borrowers).hasSize(5);

        BorrowerDto james = borrowers.stream()
                .filter(b -> "B-10001".equals(b.getId()))
                .findFirst().orElseThrow();
        assertThat(james.getFullName()).isEqualTo("James R. Mitchell");
        assertThat(james.getCreditScore()).isEqualTo(745);
        assertThat(james.getEmploymentStatus()).isEqualTo("EMPLOYED");
        assertThat(james.getLoans()).isNull();

        BorrowerDto robert = borrowers.stream()
                .filter(b -> "B-10005".equals(b.getId()))
                .findFirst().orElseThrow();
        assertThat(robert.getFullName()).isEqualTo("Robert Williams");
        assertThat(robert.getCreditScore()).isEqualTo(658);
        assertThat(robert.getEmploymentStatus()).isEqualTo("RETIRED");
    }

    @Test
    void getBorrowerByIdIncludesLoansAndHandlesNullAddressLine2() {
        BorrowerDto sarah = loanService.getBorrowerById("B-10002");
        assertThat(sarah.getId()).isEqualTo("B-10002");
        assertThat(sarah.getFullName()).isEqualTo("Sarah L. Chen");
        assertThat(sarah.getEmail()).isEqualTo("s.chen@email.com");
        assertThat(sarah.getCity()).isEqualTo("Portland");
        assertThat(sarah.getState()).isEqualTo("OR");
        assertThat(sarah.getCreditScore()).isEqualTo(780);
        assertThat(sarah.getLoans()).hasSize(1);
        assertThat(sarah.getLoans().get(0).getLoanAccountNumber()).isEqualTo("LN-2020-00398");
    }

    @Test
    void getBorrowerByIdThrowsNotFoundForUnknownId() {
        assertThatThrownBy(() -> loanService.getBorrowerById("B-99999"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("B-99999");
    }

    @Test
    void getPaymentsByLoanReturnsDateDescOrderedTypedPayments() {
        List<PaymentDto> payments = loanService.getPaymentsByLoan("LN-2019-00142");
        assertThat(payments).hasSize(2);

        PaymentDto latest = payments.get(0);
        assertThat(latest.getPaymentId()).isEqualTo("PMT-2025120001");
        assertThat(latest.getLoanAccountNumber()).isEqualTo("LN-2019-00142");
        assertThat(latest.getPaymentDate()).isEqualTo("12/15/2025");
        assertThat(latest.getTotalAmount()).isEqualTo(new BigDecimal("1487.02"));
        assertThat(latest.getPrincipalAmount()).isEqualTo(new BigDecimal("456.78"));
        assertThat(latest.getInterestAmount()).isEqualTo(new BigDecimal("1074.69"));
        assertThat(latest.getEscrowAmount()).isEqualTo(new BigDecimal("355.55"));
        assertThat(latest.getLateFee()).isEqualTo(new BigDecimal("0.00"));
        assertThat(latest.getType()).isEqualTo("Regular");
        assertThat(latest.getStatus()).isEqualTo("Posted");

        PaymentDto older = payments.get(1);
        assertThat(older.getPaymentId()).isEqualTo("PMT-2025110001");
        assertThat(older.getPaymentDate()).isEqualTo("11/15/2025");
    }

    @Test
    void getPaymentsByLoanIncludesLateFeeAndHandlesNoPaymentLoan() {
        List<PaymentDto> payments = loanService.getPaymentsByLoan("LN-2018-00089");
        assertThat(payments).hasSize(2);
        assertThat(payments.get(1).getLateFee()).isEqualTo(new BigDecimal("47.50"));

        assertThat(loanService.getPaymentsByLoan("LN-NO-PAYMENTS")).isEmpty();
    }
}
