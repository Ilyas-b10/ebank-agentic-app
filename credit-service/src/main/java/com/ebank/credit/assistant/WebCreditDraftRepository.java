package com.ebank.credit.assistant;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface WebCreditDraftRepository extends JpaRepository<WebCreditDraft, Long> {

    Optional<WebCreditDraft> findByClientId(Long clientId);

    /** Verrou pour la confirmation : deux confirmations simultanees ne creent qu'une demande. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from WebCreditDraft d where d.clientId = :clientId")
    Optional<WebCreditDraft> findForUpdate(Long clientId);

    long deleteByClientId(Long clientId);

    @Modifying
    @Query("delete from WebCreditDraft d where d.expiresAt < :now")
    int deleteExpired(Instant now);
}
