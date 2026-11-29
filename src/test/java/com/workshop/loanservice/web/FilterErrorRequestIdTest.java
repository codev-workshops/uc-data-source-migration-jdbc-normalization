package com.workshop.loanservice.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.workshop.loanservice.controller.ApiExceptionHandler;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class FilterErrorRequestIdTest {

    private static final String FAIL_HEADER = "X-Test-Fail-In-Filter";

    @TestConfiguration
    static class FailingFilterConfig {
        @Bean
        FilterRegistrationBean<Filter> failingFilter() {
            FilterRegistrationBean<Filter> registration = new FilterRegistrationBean<>((request, response, chain) -> {
                if (((HttpServletRequest) request).getHeader(FAIL_HEADER) != null) {
                    throw new IllegalStateException("filter failed: internal-secret-123");
                }
                chain.doFilter(request, response);
            });
            registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
            registration.addUrlPatterns("/api/*");
            return registration;
        }
    }

    @Autowired
    private TestRestTemplate http;

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void filterFailureKeepsTheCallersRequestIdAndHidesDetails() throws Exception {
        ResponseEntity<String> response = get("filter-err-1");

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getHeaders().getFirst(RequestIdFilter.HEADER)).isEqualTo("filter-err-1");
        JsonNode body = json.readTree(response.getBody());
        assertThat(body.path("status").asInt()).isEqualTo(500);
        assertThat(body.path("error").asText()).isEqualTo("Internal Server Error");
        assertThat(body.path("message").asText()).isEqualTo(ApiExceptionHandler.UNEXPECTED_ERROR);
        assertThat(body.path("path").asText()).isEqualTo("/api/loans");
        assertThat(body.path("requestId").asText()).isEqualTo("filter-err-1");
        assertThat(body.has("trace")).isFalse();
        assertThat(response.getBody()).doesNotContain("internal-secret-123").doesNotContain("IllegalStateException");
    }

    @Test
    void filterFailureWithoutCallerIdUsesOneGeneratedId() throws Exception {
        ResponseEntity<String> response = get(null);

        String header = response.getHeaders().getFirst(RequestIdFilter.HEADER);
        assertThat(UUID.fromString(header)).isNotNull();
        assertThat(json.readTree(response.getBody()).path("requestId").asText()).isEqualTo(header);
    }

    private ResponseEntity<String> get(String requestId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        headers.set(FAIL_HEADER, "1");
        if (requestId != null) {
            headers.set(RequestIdFilter.HEADER, requestId);
        }
        return http.exchange("/api/loans", HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }
}
