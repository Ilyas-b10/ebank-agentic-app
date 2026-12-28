package com.ebank.statement.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionException;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/** Lancement du job (planification mensuelle ou conseiller) et historique des executions. */
@Service
public class StatementRunService {

    /** Resume d'une execution. @param read nombre de comptes ayant une activite dans le mois */
    public record Run(Long id, String month, String status, String trigger, long read, int created, int existing,
                      Instant startedAt, Instant endedAt) {
    }

    private static final Logger log = LoggerFactory.getLogger(StatementRunService.class);
    private static final int HISTORY = 10;

    private final JobLauncher launcher;
    private final JobExplorer explorer;
    private final Job job;
    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();

    public StatementRunService(JobLauncher launcher, JobExplorer explorer, Job monthlyStatementJob,
                               @Value("${statement.zone:Africa/Casablanca}") ZoneId zone) {
        this.launcher = launcher;
        this.explorer = explorer;
        this.job = monthlyStatementJob;
        this.clock = Clock.system(zone);
    }

    /** Planification mensuelle : releves du mois precedent. */
    @Scheduled(cron = "${statement.schedule.cron:0 0 2 1 * *}", zone = "${statement.zone:Africa/Casablanca}")
    public void runPreviousMonth() {
        YearMonth month = YearMonth.now(clock).minusMonths(1);
        try {
            run(month, "PLANIFICATION");
        } catch (ResponseStatusException e) {
            log.error("Releves de {} non generes : {}", month, e.getReason());
        }
    }

    /**
     * Execute le job pour un mois TERMINE et attend sa fin. Le meme mois peut etre relance : requestedAt distingue
     * les executions, et les releves deja enregistres ne sont pas recrees.
     */
    public Run run(YearMonth month, String trigger) {
        if (!month.isBefore(YearMonth.now(clock))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Le relevé d'un mois n'est généré qu'une fois ce mois terminé");
        }
        if (!lock.tryLock()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Une génération est déjà en cours");
        }
        try {
            JobParameters parameters = new JobParametersBuilder()
                    .addString(StatementJobConfig.MONTH, month.toString())
                    .addLong(StatementJobConfig.REQUESTED_AT, clock.instant().toEpochMilli())
                    .addString(StatementJobConfig.TRIGGER, trigger, false)
                    .toJobParameters();
            JobExecution execution = launcher.run(job, parameters);
            Run run = toRun(execution);
            log.info("Releves de {} ({}) : {}, {} crees, {} deja existants", month, trigger, run.status(), run.created(), run.existing());
            if (execution.getStatus() != BatchStatus.COMPLETED) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Génération interrompue : opérations indisponibles. Relancez le même mois, aucun doublon ne sera créé");
            }
            return run;
        } catch (JobExecutionException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Lancement du job impossible", e);
        } finally {
            lock.unlock();
        }
    }

    /** Dernieres executions, de la plus recente a la plus ancienne. */
    public List<Run> history() {
        return explorer.getJobInstances(StatementJobConfig.JOB_NAME, 0, HISTORY).stream()
                .flatMap(instance -> explorer.getJobExecutions(instance).stream())
                .map(this::toRun)
                .toList();
    }

    private Run toRun(JobExecution execution) {
        long read = 0;
        int created = 0;
        int existing = 0;
        for (var step : execution.getStepExecutions()) {
            read += step.getReadCount();
            created += step.getExecutionContext().getInt(StatementItemWriter.CREATED, 0);
            existing += step.getExecutionContext().getInt(StatementItemWriter.EXISTING, 0);
        }
        return new Run(execution.getId(), execution.getJobParameters().getString(StatementJobConfig.MONTH),
                execution.getStatus().name(), execution.getJobParameters().getString(StatementJobConfig.TRIGGER),
                read, created, existing, instant(execution.getStartTime()), instant(execution.getEndTime()));
    }

    /** Spring Batch enregistre des dates locales, dans le fuseau de la machine. */
    private static Instant instant(LocalDateTime date) {
        return date == null ? null : date.atZone(ZoneId.systemDefault()).toInstant();
    }
}
