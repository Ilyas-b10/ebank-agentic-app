package com.ebank.analytics.streams;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Nombre d'operations et montant cumule (MAD, 2 decimales). */
public record Amount(long count, BigDecimal total) {

    public static final Amount ZERO = new Amount(0, BigDecimal.ZERO.setScale(2));

    public Amount plus(double amount) {
        return new Amount(count + 1, total.add(BigDecimal.valueOf(amount)).setScale(2, RoundingMode.HALF_UP));
    }

    public Amount plus(Amount other) {
        return new Amount(count + other.count, total.add(other.total).setScale(2, RoundingMode.HALF_UP));
    }
}
