package com.ebank.credit.repositories;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.enums.CreditStatus;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;

/** Filtres combinables pour la liste du conseiller et les statistiques. */
public final class CreditRequestSpecifications {

    private CreditRequestSpecifications() {
    }

    public static Specification<CreditRequest> hasStatus(CreditStatus status) {
        return (root, query, cb) -> status == null ? null : cb.equal(root.get("status"), status);
    }

    public static Specification<CreditRequest> hasChannel(Channel channel) {
        return (root, query, cb) -> channel == null ? null : cb.equal(root.get("channel"), channel);
    }

    public static Specification<CreditRequest> hasClient(Long clientId) {
        return (root, query, cb) -> clientId == null ? null : cb.equal(root.get("clientId"), clientId);
    }

    /** Depot dans [from, to) ; une borne nulle n'est pas appliquee. */
    public static Specification<CreditRequest> submittedBetween(Instant from, Instant to) {
        return (root, query, cb) -> {
            if (from == null && to == null) {
                return null;
            }
            if (from == null) {
                return cb.lessThan(root.get("submittedAt"), to);
            }
            if (to == null) {
                return cb.greaterThanOrEqualTo(root.get("submittedAt"), from);
            }
            return cb.and(cb.greaterThanOrEqualTo(root.get("submittedAt"), from),
                    cb.lessThan(root.get("submittedAt"), to));
        };
    }
}
