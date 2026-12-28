package com.ebank.statement.batch;

import com.ebank.statement.clients.MonthlyActivity;
import com.ebank.statement.clients.MonthlyActivity.Operation;
import com.ebank.statement.domain.MonthlyStatement;
import com.ebank.statement.domain.OperationType;
import com.ebank.statement.domain.StatementLine;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * TRAITEMENT : totaux des debits et des credits, solde d'ouverture (cloture - credits + debits) et solde apres chaque
 * operation. Un compte donne un releve.
 */
@Component
@StepScope
public class StatementItemProcessor implements ItemProcessor<MonthlyActivity, MonthlyStatement> {

    private final YearMonth month;

    public StatementItemProcessor(@Value("#{jobParameters['" + StatementJobConfig.MONTH + "']}") String month) {
        this.month = YearMonth.parse(month);
    }

    @Override
    public MonthlyStatement process(MonthlyActivity account) {
        if (account.operations().isEmpty()) {
            return null;        // aucun releve pour un compte sans operation
        }
        BigDecimal debit = total(account, OperationType.DEBIT);
        BigDecimal credit = total(account, OperationType.CREDIT);
        BigDecimal closing = money(account.closingBalance());
        BigDecimal opening = closing.subtract(credit).add(debit);

        BigDecimal balance = opening;
        List<StatementLine> lines = new ArrayList<>();
        for (Operation op : account.operations()) {
            BigDecimal amount = money(op.amount());
            balance = op.type() == OperationType.CREDIT ? balance.add(amount) : balance.subtract(amount);
            lines.add(new StatementLine(op.date(), op.type(), op.description(), amount, balance));
        }
        return new MonthlyStatement(account.accountId(), account.customerId(), account.accountType(),
                account.currency(), month, opening, closing, debit, credit, Instant.now(), lines);
    }

    private static BigDecimal total(MonthlyActivity account, OperationType type) {
        return account.operations().stream().filter(o -> o.type() == type)
                .map(o -> money(o.amount())).reduce(money(BigDecimal.ZERO), BigDecimal::add);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
