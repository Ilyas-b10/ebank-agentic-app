package com.ebank.statement.service;

import com.ebank.statement.domain.MonthlyStatement;
import com.ebank.statement.domain.OperationType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class StatementDtos {

    private StatementDtos() {
    }

    public record Summary(Long id, String accountId, String accountType, String currency, String month,
                          BigDecimal openingBalance, BigDecimal closingBalance, BigDecimal totalDebit,
                          BigDecimal totalCredit, int operationCount, Instant generatedAt) {

        static Summary from(MonthlyStatement s) {
            return new Summary(s.getId(), s.getAccountId(), s.getAccountType(), s.getCurrency(), s.getMonth(),
                    s.getOpeningBalance(), s.getClosingBalance(), s.getTotalDebit(), s.getTotalCredit(),
                    s.getOperationCount(), s.getGeneratedAt());
        }
    }

    public record Line(Instant date, OperationType type, String description, BigDecimal amount, BigDecimal balanceAfter) {
    }

    public record Detail(Summary statement, List<Line> lines) {

        static Detail from(MonthlyStatement s) {
            return new Detail(Summary.from(s), s.getLines().stream()
                    .map(l -> new Line(l.getDate(), l.getType(), l.getDescription(), l.getAmount(), l.getBalanceAfter()))
                    .toList());
        }
    }
}
