package com.ebank.credit.services;

import com.ebank.credit.dto.CreditStatsDto;
import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import com.ebank.credit.enums.Decision;
import com.ebank.credit.repositories.CreditRequestRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static com.ebank.credit.repositories.CreditRequestSpecifications.hasChannel;
import static com.ebank.credit.repositories.CreditRequestSpecifications.hasClient;
import static com.ebank.credit.repositories.CreditRequestSpecifications.hasStatus;
import static com.ebank.credit.repositories.CreditRequestSpecifications.submittedBetween;

/**
 * Point d'entree unique des demandes de credit, quel que soit le canal (REST Angular, MCP Telegram).
 * Toutes les regles metier sont ici, pas dans les controleurs ni dans le prompt du bot.
 */
@Service
public class CreditRequestService {

    static final int MAX_REASON_LENGTH = 500;

    private final CreditRequestRepository repository;
    private final ReferenceGenerator referenceGenerator;
    private final CreditRules rules;
    private final Clock clock;

    public CreditRequestService(CreditRequestRepository repository, ReferenceGenerator referenceGenerator,
                                CreditRules rules, Clock clock) {
        this.repository = repository;
        this.referenceGenerator = referenceGenerator;
        this.rules = rules;
        this.clock = clock;
    }

    /** Validation commune aux deux canaux. Leve une 400 avec un message explicite. */
    public void validate(BigDecimal amount, Integer durationMonths) {
        if (amount == null) {
            throw badRequest("Le montant est obligatoire");
        }
        if (amount.signum() <= 0) {
            throw badRequest("Le montant doit etre strictement positif");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw badRequest("Le montant ne peut pas avoir plus de 2 decimales");
        }
        if (amount.compareTo(rules.amount().max()) > 0) {
            throw badRequest("Le montant ne peut pas depasser " + rules.amount().max().toPlainString());
        }
        if (durationMonths == null) {
            throw badRequest("La duree est obligatoire");
        }
        if (durationMonths < rules.duration().min() || durationMonths > rules.duration().max()) {
            throw badRequest("La duree doit etre comprise entre " + rules.duration().min()
                    + " et " + rules.duration().max() + " mois");
        }
    }

    /** Depot d'une demande pour un client dont l'identite a ete verifiee par l'appelant. */
    @Transactional
    public CreditRequest submit(Long clientId, BigDecimal amount, Integer durationMonths, Channel channel) {
        if (clientId == null || clientId <= 0) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Client non identifie");
        }
        if (channel == null) {
            throw badRequest("Le canal est obligatoire");
        }
        validate(amount, durationMonths);
        Instant now = clock.instant();
        String reference = referenceGenerator.next(LocalDate.ofInstant(now, clock.getZone()).getYear());
        return repository.save(new CreditRequest(reference, clientId,
                amount.setScale(2), durationMonths, channel, now));
    }

    /** Detail d'une demande ; 404 si elle n'existe pas. */
    @Transactional(readOnly = true)
    public CreditRequest get(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Demande " + id + " introuvable"));
    }

    /** Detail pour un client : 403 si la demande appartient a un autre client. */
    @Transactional(readOnly = true)
    public CreditRequest getForClient(Long id, Long clientId) {
        CreditRequest request = get(id);
        if (!request.getClientId().equals(clientId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cette demande ne vous appartient pas");
        }
        return request;
    }

    @Transactional(readOnly = true)
    public List<CreditRequest> findByClient(Long clientId) {
        return repository.findByClientIdOrderBySubmittedAtDesc(clientId);
    }

    @Transactional(readOnly = true)
    public List<CreditRequest> search(CreditStatus status, Channel channel, Long clientId,
                                      LocalDate from, LocalDate to) {
        Period period = period(from, to);
        Specification<CreditRequest> spec = Specification.where(hasStatus(status))
                .and(hasChannel(channel))
                .and(hasClient(clientId))
                .and(submittedBetween(period.from(), period.to()));
        return repository.findAll(spec, Sort.by(Sort.Direction.DESC, "submittedAt"));
    }

    /** Decision du conseiller. Une demande deja traitee ne peut plus changer (409). */
    @Transactional
    public CreditRequest decide(Long id, Decision decision, String reason) {
        if (decision == null) {
            throw badRequest("La decision est obligatoire (ACCEPTER ou REFUSER)");
        }
        String cleanReason = reason == null ? null : reason.trim();
        if (cleanReason != null && cleanReason.isEmpty()) {
            cleanReason = null;
        }
        if (decision == Decision.REFUSER && cleanReason == null) {
            throw badRequest("Le motif est obligatoire pour un refus");
        }
        if (cleanReason != null && cleanReason.length() > MAX_REASON_LENGTH) {
            throw badRequest("Le motif ne peut pas depasser " + MAX_REASON_LENGTH + " caracteres");
        }
        CreditRequest request = get(id);
        if (request.getStatus() != CreditStatus.EN_ATTENTE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "La demande " + request.getReference() + " a deja ete traitee (" + request.getStatus() + ")");
        }
        request.decide(decision == Decision.ACCEPTER ? CreditStatus.ACCEPTEE : CreditStatus.REFUSEE,
                cleanReason, clock.instant());
        // flush immediat : un conflit de version (decision concurrente) remonte ici en 409
        return repository.saveAndFlush(request);
    }

    /** Indicateurs du tableau de bord, filtres sur la date de depot (bornes incluses). */
    @Transactional(readOnly = true)
    public CreditStatsDto stats(LocalDate from, LocalDate to) {
        Period period = period(from, to);
        Specification<CreditRequest> inPeriod = submittedBetween(period.from(), period.to());
        long pending = repository.count(Specification.where(inPeriod).and(hasStatus(CreditStatus.EN_ATTENTE)));
        long accepted = repository.count(Specification.where(inPeriod).and(hasStatus(CreditStatus.ACCEPTEE)));
        long refused = repository.count(Specification.where(inPeriod).and(hasStatus(CreditStatus.REFUSEE)));

        List<Object[]> times = repository.findDecisionTimes(
                period.from() == null ? Instant.EPOCH : period.from(),
                period.to() == null ? Instant.parse("9999-12-31T00:00:00Z") : period.to());
        Double averageHours = null;
        String averageLabel = null;
        if (!times.isEmpty()) {
            long totalSeconds = 0;
            for (Object[] row : times) {
                totalSeconds += Duration.between((Instant) row[0], (Instant) row[1]).getSeconds();
            }
            long averageSeconds = totalSeconds / times.size();
            averageHours = Math.round(averageSeconds / 36.0) / 100.0;
            averageLabel = humanize(Duration.ofSeconds(averageSeconds));
        }
        return new CreditStatsDto(from, to, pending, accepted, refused, pending + accepted + refused,
                times.size(), averageHours, averageLabel);
    }

    private Period period(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw badRequest("La date de debut doit preceder la date de fin");
        }
        ZoneId zone = clock.getZone();
        return new Period(from == null ? null : from.atStartOfDay(zone).toInstant(),
                to == null ? null : to.plusDays(1).atStartOfDay(zone).toInstant());
    }

    static String humanize(Duration d) {
        long days = d.toDays();
        long hours = d.toHoursPart();
        long minutes = d.toMinutesPart();
        if (days > 0) {
            return days + " j " + hours + " h";
        }
        if (hours > 0) {
            return hours + " h " + minutes + " min";
        }
        return Math.max(minutes, 0) + " min";
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    /** Periode [from, to) en instants ; une borne nulle signifie "sans limite". */
    private record Period(Instant from, Instant to) {
    }
}
