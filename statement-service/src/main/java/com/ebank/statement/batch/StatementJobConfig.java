package com.ebank.statement.batch;

import com.ebank.statement.clients.MonthlyActivity;
import com.ebank.statement.domain.MonthlyStatement;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.DefaultJobParametersValidator;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Job « monthlyStatementJob » : une etape en lots de 20 comptes.
 * ActivityItemReader (lecture) -> StatementItemProcessor (calculs) -> StatementItemWriter (enregistrement).
 */
@Configuration
@EnableScheduling
public class StatementJobConfig {

    public static final String JOB_NAME = "monthlyStatementJob";
    /** Parametre du job : mois a traiter, au format AAAA-MM. */
    public static final String MONTH = "month";
    static final String REQUESTED_AT = "requestedAt";
    static final String TRIGGER = "trigger";

    private static final int CHUNK_SIZE = 20;

    @Bean
    Job monthlyStatementJob(JobRepository jobRepository, Step monthlyStatementStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .validator(new DefaultJobParametersValidator(new String[]{MONTH, REQUESTED_AT}, new String[]{TRIGGER}))
                .start(monthlyStatementStep)
                .build();
    }

    @Bean
    Step monthlyStatementStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                              ActivityItemReader reader, StatementItemProcessor processor, StatementItemWriter writer) {
        return new StepBuilder("monthlyStatementStep", jobRepository)
                .<MonthlyActivity, MonthlyStatement>chunk(CHUNK_SIZE, transactionManager)
                .reader(reader)
                .processor(processor)
                .writer(writer)
                .build();
    }
}
