package com.ebank.statement.batch;

import com.ebank.statement.clients.EbankOperationsClient;
import com.ebank.statement.clients.MonthlyActivity;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.ItemReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * LECTURE : comptes ayant au moins une operation pendant le mois passe en parametre du job, avec ces operations.
 * Un element = un compte. Les comptes sont lus page par page dans ebank-service.
 */
@Component
@StepScope
public class ActivityItemReader implements ItemReader<MonthlyActivity> {

    private final EbankOperationsClient ebank;
    private final YearMonth month;
    private final int pageSize;

    private final Deque<MonthlyActivity> buffer = new ArrayDeque<>();
    private int nextPage;
    private boolean exhausted;

    public ActivityItemReader(EbankOperationsClient ebank,
                              @Value("#{jobParameters['" + StatementJobConfig.MONTH + "']}") String month,
                              @Value("${statement.batch.page-size:50}") int pageSize) {
        this.ebank = ebank;
        this.month = YearMonth.parse(month);
        this.pageSize = pageSize;
    }

    @Override
    public MonthlyActivity read() {
        while (buffer.isEmpty() && !exhausted) {
            MonthlyActivity.Page page = ebank.monthlyActivity(month, nextPage++, pageSize);
            buffer.addAll(page.accounts());
            exhausted = !page.hasNext();
        }
        return buffer.poll();       // null : fin de la lecture
    }
}
