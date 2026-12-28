package com.ebank.statement.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Releve mensuel d'un compte. Il est definitif : une fois enregistre, il n'est plus modifie. La contrainte unique
 * (compte, mois) garantit en base qu'il n'existe jamais deux releves d'un compte pour le meme mois.
 */
@Entity
@Table(name = "monthly_statement", uniqueConstraints = @UniqueConstraint(name = "uk_statement_account_month",
        columnNames = {"account_id", "statement_month"}))
public class MonthlyStatement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false, length = 64)
    private String accountId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "account_type", nullable = false, length = 30)
    private String accountType;

    @Column(nullable = false, length = 3)
    private String currency;

    /** Mois au format AAAA-MM. */
    @Column(name = "statement_month", nullable = false, length = 7)
    private String month;

    @Column(name = "opening_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal openingBalance;

    @Column(name = "closing_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal closingBalance;

    @Column(name = "total_debit", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalDebit;

    @Column(name = "total_credit", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalCredit;

    @Column(name = "operation_count", nullable = false)
    private int operationCount;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @ElementCollection
    @CollectionTable(name = "monthly_statement_line", joinColumns = @JoinColumn(name = "statement_id"))
    @OrderColumn(name = "line_number")
    private List<StatementLine> lines = new ArrayList<>();

    protected MonthlyStatement() {
    }

    public MonthlyStatement(String accountId, Long customerId, String accountType, String currency, YearMonth month,
                            BigDecimal openingBalance, BigDecimal closingBalance, BigDecimal totalDebit,
                            BigDecimal totalCredit, Instant generatedAt, List<StatementLine> lines) {
        this.accountId = accountId;
        this.customerId = customerId;
        this.accountType = accountType;
        this.currency = currency;
        this.month = month.toString();
        this.openingBalance = openingBalance;
        this.closingBalance = closingBalance;
        this.totalDebit = totalDebit;
        this.totalCredit = totalCredit;
        this.operationCount = lines.size();
        this.generatedAt = generatedAt;
        this.lines = new ArrayList<>(lines);
    }

    public Long getId() {
        return id;
    }

    public String getAccountId() {
        return accountId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public String getAccountType() {
        return accountType;
    }

    public String getCurrency() {
        return currency;
    }

    public String getMonth() {
        return month;
    }

    public BigDecimal getOpeningBalance() {
        return openingBalance;
    }

    public BigDecimal getClosingBalance() {
        return closingBalance;
    }

    public BigDecimal getTotalDebit() {
        return totalDebit;
    }

    public BigDecimal getTotalCredit() {
        return totalCredit;
    }

    public int getOperationCount() {
        return operationCount;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public List<StatementLine> getLines() {
        return lines;
    }
}
