package com.ebank.credit.services;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/** Bornes de validation communes aux deux canaux (proprietes credit.*). */
@ConfigurationProperties(prefix = "credit")
public record CreditRules(Amount amount, Duration duration) {

    public record Amount(BigDecimal max) {
    }

    public record Duration(int min, int max) {
    }
}
