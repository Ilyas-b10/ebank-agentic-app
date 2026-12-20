package com.ebank.credit.services;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import com.ebank.credit.repositories.CreditRequestRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Donnees de demo (credit.demo.enabled=true, base vide uniquement) : deux demandes par client, sur les deux canaux.
 * Les identifiants sont ceux des clients customer-service relies aux comptes Keycloak de demo.
 */
@Component
@ConditionalOnProperty(name = "credit.demo.enabled", havingValue = "true")
class DemoDataLoader implements CommandLineRunner {

    /** Mohamed dans customer-service, relie au compte Keycloak client1. */
    static final long CLIENT1_ID = 1L;
    /** Hassan dans customer-service, relie au compte Keycloak client2. */
    static final long CLIENT2_ID = 2L;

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
        seed(year, CLIENT1_ID, "120000", 84, Channel.ANGULAR, now.minus(Duration.ofDays(6)), CreditStatus.ACCEPTEE,
                "Dossier complet, capacite de remboursement suffisante", Duration.ofHours(26));
        seed(year, CLIENT1_ID, "35000", 36, Channel.TELEGRAM, now.minus(Duration.ofDays(2)), CreditStatus.EN_ATTENTE,
                null, null);
        seed(year, CLIENT2_ID, "900000", 300, Channel.ANGULAR, now.minus(Duration.ofDays(4)), CreditStatus.REFUSEE,
                "Taux d'endettement superieur a 40 %", Duration.ofHours(50));
        seed(year, CLIENT2_ID, "15000", 12, Channel.TELEGRAM, now.minus(Duration.ofHours(5)), CreditStatus.EN_ATTENTE,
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
