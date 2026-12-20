package com.ebank.credit.telegram;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Liaison d'un chat Telegram a un client.
 * <ul>
 *   <li>Le client, authentifie dans Angular (JWT), obtient un code a usage unique et limite dans le temps.</li>
 *   <li>Il envoie /lier CODE au bot ; le code du bot (pas le LLM) transmet le code et le chatId Telegram.</li>
 * </ul>
 * Le code n'est jamais stocke en clair (empreinte SHA-256). Les essais rates sont limites par chat.
 */
@Service
public class TelegramLinkService {

    /** Sans caracteres ambigus (0/O, 1/I/L). */
    static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    static final int CODE_LENGTH = 8;

    public record GeneratedCode(String code, Instant expiresAt, java.time.Duration ttl) {
    }

    private final TelegramLinkCodeRepository codes;
    private final TelegramLinkRepository links;
    private final CreditDraftRepository drafts;
    private final TelegramRules rules;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    /** Essais rates par chat (en memoire : remis a zero au redemarrage, suffisant pour la limite anti-essais). */
    private final Map<Long, Deque<Instant>> failures = new ConcurrentHashMap<>();

    public TelegramLinkService(TelegramLinkCodeRepository codes, TelegramLinkRepository links,
                               CreditDraftRepository drafts, TelegramRules rules, Clock clock) {
        this.codes = codes;
        this.links = links;
        this.drafts = drafts;
        this.rules = rules;
        this.clock = clock;
    }

    /** CLIENT : nouveau code ; les codes precedents encore valides sont annules. */
    @Transactional
    public GeneratedCode generateCode(Long clientId) {
        Instant now = clock.instant();
        codes.invalidateForClient(clientId, now);
        String code = randomCode();
        Instant expiresAt = now.plus(rules.linkCodeTtl());
        codes.save(new TelegramLinkCode(clientId, hash(code), now, expiresAt));
        return new GeneratedCode(code, expiresAt, rules.linkCodeTtl());
    }

    @Transactional(readOnly = true)
    public Optional<TelegramLink> linkOfClient(Long clientId) {
        return links.findByClientId(clientId);
    }

    /** CLIENT : deliaison ; le brouillon eventuel du chat est supprime. */
    @Transactional
    public void unlink(Long clientId) {
        links.findByClientId(clientId).ifPresent(link -> {
            drafts.deleteByChatId(link.getChatId());
            links.delete(link);
        });
    }

    /**
     * Bot : /lier CODE. Le chatId vient du message Telegram, lu par le code du bot.
     * 429 si trop d'essais rates, 400 si le code est inconnu, expire ou deja utilise.
     */
    @Transactional
    public TelegramLink link(Long chatId, String rawCode) {
        if (chatId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "chatId obligatoire");
        }
        Instant now = clock.instant();
        if (tooManyFailures(chatId, now)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Trop d'essais : réessayez dans quelques minutes avec un nouveau code");
        }
        String code = normalize(rawCode);
        Optional<TelegramLinkCode> found = code.length() == CODE_LENGTH ? codes.findByCodeHash(hash(code)) : Optional.empty();
        if (found.isEmpty() || !found.get().usableAt(now)) {
            recordFailure(chatId, now);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Code invalide ou expiré : générez-en un nouveau depuis votre espace client");
        }
        TelegramLinkCode linkCode = found.get();
        linkCode.markUsed(now);
        Long clientId = linkCode.getClientId();
        // Un client a au plus un chat, un chat appartient a un seul client : on remplace les liaisons existantes.
        links.findByClientId(clientId).ifPresent(old -> {
            drafts.deleteByChatId(old.getChatId());
            links.delete(old);
        });
        links.findById(chatId).ifPresent(old -> {
            drafts.deleteByChatId(chatId);
            links.delete(old);
        });
        links.flush();
        failures.remove(chatId);
        return links.save(new TelegramLink(chatId, clientId, now));
    }

    /** Client relie a un chat ; vide si le chat n'est pas relie. */
    @Transactional(readOnly = true)
    public Optional<Long> clientIdOfChat(Long chatId) {
        return chatId == null ? Optional.empty() : links.findById(chatId).map(TelegramLink::getClientId);
    }

    @Scheduled(fixedDelayString = "PT10M")
    @Transactional
    public void purgeExpiredCodes() {
        codes.deleteExpiredBefore(clock.instant().minus(rules.linkCodeTtl()));
    }

    static String normalize(String raw) {
        return raw == null ? "" : raw.replaceAll("[\\s-]", "").toUpperCase();
    }

    static String hash(String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    private boolean tooManyFailures(Long chatId, Instant now) {
        Deque<Instant> recent = failures.get(chatId);
        if (recent == null) {
            return false;
        }
        synchronized (recent) {
            Instant limit = now.minus(rules.failureWindow());
            while (!recent.isEmpty() && recent.peekFirst().isBefore(limit)) {
                recent.pollFirst();
            }
            return recent.size() >= rules.maxFailures();
        }
    }

    private void recordFailure(Long chatId, Instant now) {
        Deque<Instant> recent = failures.computeIfAbsent(chatId, id -> new ArrayDeque<>());
        synchronized (recent) {
            recent.addLast(now);
        }
    }
}
