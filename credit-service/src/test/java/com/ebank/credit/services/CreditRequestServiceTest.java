package com.ebank.credit.services;

import com.ebank.credit.dto.CreditStatsDto;
import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import com.ebank.credit.enums.Decision;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = "spring.cloud.config.enabled=false")
@Import({CreditRequestService.class, ReferenceGenerator.class, ReferenceSequenceInitializer.class,
        CreditRequestServiceTest.Config.class})
class CreditRequestServiceTest {

    @TestConfiguration
    @EnableConfigurationProperties(CreditRules.class)
    static class Config {
        @Bean
        MutableClock clock() {
            return new MutableClock(Instant.parse("2026-03-10T09:00:00Z"));
        }
    }

    @Autowired
    CreditRequestService service;

    @Autowired
    MutableClock clock;

    @BeforeEach
    void resetClock() {
        clock.set(Instant.parse("2026-03-10T09:00:00Z"));
    }

    @Test
    void submitCreatesPendingRequestWithReadableReference() {
        CreditRequest r = service.submit(1L, new BigDecimal("50000"), 60, Channel.ANGULAR);

        assertThat(r.getId()).isNotNull();
        assertThat(r.getReference()).matches("CR-2026-\\d{4}");
        assertThat(r.getStatus()).isEqualTo(CreditStatus.EN_ATTENTE);
        assertThat(r.getChannel()).isEqualTo(Channel.ANGULAR);
        assertThat(r.getSubmittedAt()).isEqualTo(clock.instant());
        assertThat(r.getDecidedAt()).isNull();
    }

    @Test
    void referencesAreSequential() {
        String first = service.submit(1L, new BigDecimal("1000"), 12, Channel.ANGULAR).getReference();
        String second = service.submit(2L, new BigDecimal("2000"), 12, Channel.TELEGRAM).getReference();

        int n1 = Integer.parseInt(first.substring("CR-2026-".length()));
        int n2 = Integer.parseInt(second.substring("CR-2026-".length()));
        assertThat(n2).isEqualTo(n1 + 1);
    }

    @Test
    void validationIsSharedAndRejectsInvalidValues() {
        assertBadRequest(() -> service.submit(1L, BigDecimal.ZERO, 12, Channel.ANGULAR));
        assertBadRequest(() -> service.submit(1L, new BigDecimal("-5"), 12, Channel.TELEGRAM));
        assertBadRequest(() -> service.submit(1L, null, 12, Channel.ANGULAR));
        assertBadRequest(() -> service.submit(1L, new BigDecimal("10.123"), 12, Channel.ANGULAR));
        assertBadRequest(() -> service.submit(1L, new BigDecimal("5000000.01"), 12, Channel.ANGULAR));
        assertBadRequest(() -> service.submit(1L, new BigDecimal("1000"), 5, Channel.ANGULAR));
        assertBadRequest(() -> service.submit(1L, new BigDecimal("1000"), 361, Channel.TELEGRAM));
        assertBadRequest(() -> service.submit(1L, new BigDecimal("1000"), null, Channel.ANGULAR));

        // bornes incluses
        service.submit(1L, new BigDecimal("5000000"), 6, Channel.ANGULAR);
        service.submit(1L, new BigDecimal("0.01"), 360, Channel.TELEGRAM);
    }

    @Test
    void submitWithoutVerifiedClientIsRejected() {
        assertThatThrownBy(() -> service.submit(null, new BigDecimal("1000"), 12, Channel.ANGULAR))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void refusalRequiresReason() {
        Long id = service.submit(1L, new BigDecimal("1000"), 12, Channel.ANGULAR).getId();

        assertBadRequest(() -> service.decide(id, Decision.REFUSER, null));
        assertBadRequest(() -> service.decide(id, Decision.REFUSER, "   "));
        assertBadRequest(() -> service.decide(id, Decision.ACCEPTER, null));
        assertBadRequest(() -> service.decide(id, Decision.ACCEPTER, "  "));
        assertBadRequest(() -> service.decide(id, null, "x"));

        CreditRequest refused = service.decide(id, Decision.REFUSER, "  Revenus insuffisants ");
        assertThat(refused.getStatus()).isEqualTo(CreditStatus.REFUSEE);
        assertThat(refused.getDecisionReason()).isEqualTo("Revenus insuffisants");
        assertThat(refused.getDecidedAt()).isNotNull();
    }

    @Test
    void processedRequestCannotChangeDecision() {
        Long id = service.submit(1L, new BigDecimal("1000"), 12, Channel.TELEGRAM).getId();
        CreditRequest accepted = service.decide(id, Decision.ACCEPTER, "Dossier complet");
        assertThat(accepted.getStatus()).isEqualTo(CreditStatus.ACCEPTEE);

        assertThatThrownBy(() -> service.decide(id, Decision.REFUSER, "Changement d'avis"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertThatThrownBy(() -> service.decide(id, Decision.ACCEPTER, "Dossier complet"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void decideUnknownRequestIs404() {
        assertThatThrownBy(() -> service.decide(999_999L, Decision.ACCEPTER, "Dossier complet"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void clientCanOnlyReadOwnRequest() {
        Long id = service.submit(7L, new BigDecimal("1000"), 12, Channel.ANGULAR).getId();

        assertThat(service.getForClient(id, 7L).getClientId()).isEqualTo(7L);
        assertThatThrownBy(() -> service.getForClient(id, 8L))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void myRequestsOnlyReturnsOwnRequests() {
        service.submit(7L, new BigDecimal("1000"), 12, Channel.ANGULAR);
        service.submit(8L, new BigDecimal("2000"), 12, Channel.TELEGRAM);

        assertThat(service.findByClient(7L)).extracting(CreditRequest::getClientId).containsOnly(7L);
    }

    @Test
    void statsCountByStatusAndAverageDelayWithinPeriod() {
        // periode de test isolee : juin 2026
        clock.set(Instant.parse("2026-06-01T08:00:00Z"));
        Long a = service.submit(1L, new BigDecimal("1000"), 12, Channel.ANGULAR).getId();
        Long b = service.submit(2L, new BigDecimal("2000"), 24, Channel.TELEGRAM).getId();
        service.submit(1L, new BigDecimal("3000"), 36, Channel.TELEGRAM);

        clock.set(Instant.parse("2026-06-01T10:00:00Z"));            // +2 h
        service.decide(a, Decision.ACCEPTER, "Dossier complet");
        clock.set(Instant.parse("2026-06-01T14:00:00Z"));            // +6 h
        service.decide(b, Decision.REFUSER, "Endettement");

        // hors periode (juillet)
        clock.set(Instant.parse("2026-07-15T08:00:00Z"));
        service.submit(1L, new BigDecimal("4000"), 12, Channel.ANGULAR);

        CreditStatsDto june = service.stats(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 30));
        assertThat(june.pending()).isEqualTo(1);
        assertThat(june.accepted()).isEqualTo(1);
        assertThat(june.refused()).isEqualTo(1);
        assertThat(june.total()).isEqualTo(3);
        assertThat(june.decidedCount()).isEqualTo(2);
        assertThat(june.averageDecisionDelayHours()).isEqualTo(4.0);
        assertThat(june.averageDecisionDelay()).isEqualTo("4 h 0 min");

        CreditStatsDto july = service.stats(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31));
        assertThat(july.pending()).isEqualTo(1);
        assertThat(july.decidedCount()).isZero();
        assertThat(july.averageDecisionDelayHours()).isNull();
    }

    @Test
    void statsRejectInvertedPeriod() {
        assertBadRequest(() -> service.stats(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 6, 1)));
    }

    @Test
    void humanizeFormatsDurations() {
        assertThat(CreditRequestService.humanize(Duration.ofMinutes(45))).isEqualTo("45 min");
        assertThat(CreditRequestService.humanize(Duration.ofHours(26))).isEqualTo("1 j 2 h");
    }

    private static void assertBadRequest(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    /** Horloge reglable pour tester les delais de decision. */
    static class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant instant) {
            this.now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
