package com.workshop.loanservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app.loan-service")
public record LoanServiceProperties(@DefaultValue("legacy") LoanServiceMode mode) {
}
