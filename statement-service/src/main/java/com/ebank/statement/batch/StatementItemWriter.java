package com.ebank.statement.batch;

import com.ebank.statement.domain.MonthlyStatement;
import com.ebank.statement.domain.MonthlyStatementRepository;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.item.ItemWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * ECRITURE : enregistre un releve par compte et par mois. Un releve deja enregistre est definitif : il est compte
 * comme « deja existant » et laisse tel quel. La contrainte unique de la base reste le dernier garde-fou.
 */
@Component
@StepScope
public class StatementItemWriter implements ItemWriter<MonthlyStatement> {

    static final String CREATED = "statements.created";
    static final String EXISTING = "statements.existing";

    private final MonthlyStatementRepository repository;
    private final ExecutionContext context;

    public StatementItemWriter(MonthlyStatementRepository repository,
                               @Value("#{stepExecution}") StepExecution stepExecution) {
        this.repository = repository;
        this.context = stepExecution.getExecutionContext();
    }

    @Override
    public void write(Chunk<? extends MonthlyStatement> chunk) {
        int created = 0;
        int existing = 0;
        for (MonthlyStatement statement : chunk) {
            if (repository.existsByAccountIdAndMonth(statement.getAccountId(), statement.getMonth())) {
                existing++;
            } else {
                repository.save(statement);
                created++;
            }
        }
        repository.flush();
        context.putInt(CREATED, context.getInt(CREATED, 0) + created);
        context.putInt(EXISTING, context.getInt(EXISTING, 0) + existing);
    }
}
