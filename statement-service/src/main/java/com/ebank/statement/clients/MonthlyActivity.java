package com.ebank.statement.clients;

import com.ebank.statement.domain.OperationType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Un compte et ses operations du mois, tels que renvoyes par ebank-service (du plus ancien au plus recent). */
public record MonthlyActivity(String accountId, Long customerId, String accountType, String currency,
                              BigDecimal closingBalance, List<Operation> operations) {

    public record Operation(Long id, Instant date, OperationType type, BigDecimal amount, String description) {
    }

    public record Page(String month, int page, boolean hasNext, long totalAccounts, List<MonthlyActivity> accounts) {
    }
}
