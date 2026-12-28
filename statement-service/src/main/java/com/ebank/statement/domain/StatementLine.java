package com.ebank.statement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.math.BigDecimal;
import java.time.Instant;

/** Une operation du releve, avec le solde du compte juste apres. */
@Embeddable
public class StatementLine {

    @Column(name = "operation_date", nullable = false)
    private Instant date;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", nullable = false, length = 10)
    private OperationType type;

    private String description;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, precision = 19, scale = 2)
    private BigDecimal balanceAfter;

    protected StatementLine() {
    }

    public StatementLine(Instant date, OperationType type, String description, BigDecimal amount, BigDecimal balanceAfter) {
        this.date = date;
        this.type = type;
        this.description = description;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
    }

    public Instant getDate() {
        return date;
    }

    public OperationType getType() {
        return type;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }
}
