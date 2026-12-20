package com.ebank.credit.repositories;

import com.ebank.credit.entities.CreditRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface CreditRequestRepository extends JpaRepository<CreditRequest, Long>,
        JpaSpecificationExecutor<CreditRequest> {

    List<CreditRequest> findByClientIdOrderBySubmittedAtDesc(Long clientId);

    /** Dates de depot et de decision des demandes traitees dont le depot tombe dans [from, to). */
    @Query("""
            select c.submittedAt, c.decidedAt from CreditRequest c
            where c.decidedAt is not null
              and c.submittedAt >= :from and c.submittedAt < :to
            """)
    List<Object[]> findDecisionTimes(@Param("from") Instant from, @Param("to") Instant to);
}
