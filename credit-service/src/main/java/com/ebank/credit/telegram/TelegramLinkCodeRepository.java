package com.ebank.credit.telegram;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface TelegramLinkCodeRepository extends JpaRepository<TelegramLinkCode, Long> {

    Optional<TelegramLinkCode> findByCodeHash(String codeHash);

    /** Un nouveau code annule les codes encore valides du meme client (contexte synchronise apres la requete). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update TelegramLinkCode c set c.usedAt = :now where c.clientId = :clientId and c.usedAt is null")
    int invalidateForClient(Long clientId, Instant now);

    @Modifying
    @Query("delete from TelegramLinkCode c where c.expiresAt < :before")
    int deleteExpiredBefore(Instant before);
}
