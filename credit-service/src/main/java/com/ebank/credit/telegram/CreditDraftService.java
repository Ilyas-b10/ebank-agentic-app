package com.ebank.credit.telegram;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.services.CreditRequestService;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;

/**
 * Depot Telegram en deux temps, impose cote serveur :
 * <ol>
 *   <li>prepare : valide et cree un BROUILLON (ce n'est pas une demande) ;</li>
 *   <li>confirm : seulement depuis un message Telegram POSTERIEUR a celui du brouillon (le client a vu le
 *       recapitulatif et a repondu), transforme le brouillon en demande TELEGRAM et renvoie sa reference.</li>
 * </ol>
 * Un echange abandonne avant confirmation ne cree aucune demande : le brouillon expire puis est purge.
 * Le client est toujours resolu par la liaison du chat, jamais par un identifiant fourni par le LLM.
 */
@Service
public class CreditDraftService {

    public record DraftView(BigDecimal amount, int durationMonths, Instant expiresAt) {
    }

    public record Confirmation(String reference, BigDecimal amount, int durationMonths, boolean alreadyConfirmed) {
    }

    private final CreditDraftRepository drafts;
    private final TelegramLinkService links;
    private final CreditRequestService credits;
    private final TelegramRules rules;
    private final Clock clock;

    public CreditDraftService(CreditDraftRepository drafts, TelegramLinkService links, CreditRequestService credits,
                              TelegramRules rules, Clock clock) {
        this.drafts = drafts;
        this.links = links;
        this.credits = credits;
        this.rules = rules;
        this.clock = clock;
    }

    @Transactional
    public DraftView prepare(Long chatId, Long messageId, BigDecimal amount, Integer durationMonths) {
        Long clientId = linkedClient(chatId);
        requireMessageId(messageId);
        credits.validate(amount, durationMonths);
        Instant now = clock.instant();
        drafts.deleteByChatId(chatId);
        drafts.flush();
        CreditDraft draft = drafts.save(new CreditDraft(chatId, clientId, amount.setScale(2), durationMonths,
                messageId, now, now.plus(rules.draftTtl())));
        return new DraftView(draft.getAmount(), draft.getDurationMonths(), draft.getExpiresAt());
    }

    /** Pas de rollback sur les refus : un brouillon expire ou invalide est bien supprime. */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Confirmation confirm(Long chatId, Long messageId) {
        Long clientId = linkedClient(chatId);
        requireMessageId(messageId);
        Instant now = clock.instant();
        CreditDraft draft = drafts.findForUpdate(chatId).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.CONFLICT, "Aucun brouillon en cours : preparez d'abord la demande (montant et duree)"));
        if (draft.getConfirmedReference() != null) {
            return new Confirmation(draft.getConfirmedReference(), draft.getAmount(), draft.getDurationMonths(), true);
        }
        if (draft.expiredAt(now)) {
            drafts.delete(draft);
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le brouillon a expire sans confirmation : aucune demande n'a ete creee, recommencez");
        }
        if (!draft.getClientId().equals(clientId)) {
            drafts.delete(draft);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Brouillon invalide : recommencez la demande");
        }
        if (messageId <= draft.getSourceMessageId()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Confirmation refusee : le client doit d'abord voir le recapitulatif puis confirmer "
                            + "explicitement dans un nouveau message");
        }
        CreditRequest created = credits.submit(clientId, draft.getAmount(), draft.getDurationMonths(), Channel.TELEGRAM);
        draft.confirmed(created.getReference());
        return new Confirmation(created.getReference(), created.getAmount(), created.getDurationMonths(), false);
    }

    /**
     * Brouillon en attente de confirmation pour ce chat (ni expire, ni deja confirme) ; vide sinon, y compris si le
     * chat n'est pas relie. Permet au bot de traiter un « oui » / « non » par le code, sans le LLM.
     */
    @Transactional(readOnly = true)
    public java.util.Optional<CreditDraft> pending(Long chatId) {
        if (links.clientIdOfChat(chatId).isEmpty()) {
            return java.util.Optional.empty();
        }
        Instant now = clock.instant();
        return drafts.findByChatId(chatId)
                .filter(d -> d.getConfirmedReference() == null && !d.expiredAt(now));
    }

    /** Abandon explicite : le brouillon est supprime, rien n'est cree. Renvoie false s'il n'y en avait pas. */
    @Transactional
    public boolean cancel(Long chatId) {
        linkedClient(chatId);
        return drafts.findByChatId(chatId)
                .filter(d -> d.getConfirmedReference() == null)
                .map(d -> {
                    drafts.delete(d);
                    return true;
                })
                .orElse(false);
    }

    /** Les brouillons expires (abandonnes ou deja confirmes) disparaissent. */
    @Scheduled(fixedDelayString = "PT5M")
    @Transactional
    public void purgeExpired() {
        drafts.deleteExpired(clock.instant());
    }

    private Long linkedClient(Long chatId) {
        return links.clientIdOfChat(chatId).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Compte Telegram non relie : le client doit d'abord lier son compte depuis son espace client EBank"));
    }

    private static void requireMessageId(Long messageId) {
        if (messageId == null || messageId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "messageId obligatoire");
        }
    }
}
