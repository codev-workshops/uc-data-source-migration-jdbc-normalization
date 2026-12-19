package com.workshop.loanservice;

import com.workshop.loanservice.service.ReadMode;
import com.workshop.loanservice.service.ReadModeHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The legacy service threw RuntimeException for unknown ids, surfacing as HTTP 500.
 * The migrated service keeps that contract in every read mode; an unknown loan's payment list
 * stays an empty array.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NotFoundBehaviourTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ReadModeHolder readMode;

    @AfterEach
    void restoreDefaultMode() {
        readMode.set(ReadMode.MODERN);
    }

    @ParameterizedTest
    @EnumSource(ReadMode.class)
    void unknownLoanReturns500(ReadMode mode) {
        readMode.set(mode);
        ResponseEntity<String> response = rest.getForEntity("/api/loans/LN-DOES-NOT-EXIST", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ParameterizedTest
    @EnumSource(ReadMode.class)
    void unknownBorrowerReturns500(ReadMode mode) {
        readMode.set(mode);
        ResponseEntity<String> response = rest.getForEntity("/api/borrowers/B-99999", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ParameterizedTest
    @EnumSource(ReadMode.class)
    void paymentsForUnknownLoanIsEmptyList(ReadMode mode) {
        readMode.set(mode);
        ResponseEntity<String> response = rest.getForEntity("/api/loans/LN-DOES-NOT-EXIST/payments", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("[]");
    }
}
