package com.ebank.credit.services;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import com.ebank.credit.repositories.CreditRequestRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

/** Profil dev, base vide uniquement : quelques demandes sur les deux canaux pour un tableau de bord non vide. */
@Component
@Profile("dev")
class DemoDataLoader implements CommandLineRunner {

    private final CreditRequestRepository repository;
    private final ReferenceGenerator referenceGenerator;
    private final Clock clock;

    DemoDataLoader(CreditRequestRepository repository, ReferenceGenerator referenceGenerator, Clock clock) {
        this.repository = repository;
        this.referenceGenerator = referenceGenerator;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(String... args) {
        if (repository.count() > 0) {
            return;
        }
        Instant now = clock.instant();
        int year = LocalDate.ofInstant(now, clock.getZone()).getYear();
        seed(year, 1L, "120000", 84, Channel.ANGULAR, now.minus(Duration.ofDays(6)), CreditStatus.ACCEPTEE,
                "Dossier complet, capacite de remboursement suffisante", Duration.ofHours(26));
        seed(year, 1L, "35000", 36, Channel.TELEGRAM, now.minus(Duration.ofDays(2)), CreditStatus.EN_ATTENTE,
                null, null);
        seed(year, 2L, "900000", 300, Channel.ANGULAR, now.minus(Duration.ofDays(4)), CreditStatus.REFUSEE,
                "Taux d'endettement superieur a 40 %", Duration.ofHours(50));
        seed(year, 2L, "15000", 12, Channel.TELEGRAM, now.minus(Duration.ofHours(5)), CreditStatus.EN_ATTENTE,
                null, null);
    }

    private void seed(int year, Long clientId, String amount, int months, Channel channel, Instant submittedAt,
                      CreditStatus status, String reason, Duration decisionDelay) {
        CreditRequest request = new CreditRequest(referenceGenerator.next(year), clientId,
                new BigDecimal(amount).setScale(2), months, channel, submittedAt);
        if (status != CreditStatus.EN_ATTENTE) {
            request.decide(status, reason, submittedAt.plus(decisionDelay));
        }
        repository.save(request);
    }
}
