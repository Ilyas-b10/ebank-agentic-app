package com.ebank.credit.telegram;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface CreditDraftRepository extends JpaRepository<CreditDraft, Long> {

    Optional<CreditDraft> findByChatId(Long chatId);

    /** Verrou pour la confirmation : deux confirmations simultanees ne creent qu'une demande. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from CreditDraft d where d.chatId = :chatId")
    Optional<CreditDraft> findForUpdate(Long chatId);

    /** Suppression derivee (entite par entite) : le contexte de persistance reste coherent. */
    long deleteByChatId(Long chatId);

    @Modifying
    @Query("delete from CreditDraft d where d.expiresAt < :now")
    int deleteExpired(Instant now);
}
