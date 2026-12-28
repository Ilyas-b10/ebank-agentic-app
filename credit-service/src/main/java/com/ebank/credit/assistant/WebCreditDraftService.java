package com.ebank.credit.assistant;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.enums.Channel;
import com.ebank.credit.services.CreditRequestService;
import com.ebank.credit.telegram.CreditDraftService.Confirmation;
import com.ebank.credit.telegram.CreditDraftService.DraftView;
import com.ebank.credit.telegram.TelegramRules;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Depot en deux temps par l'assistant IA de l'espace client, avec les MEMES regles que le depot Telegram :
 * <ol>
 *   <li>prepare : valide (CreditRequestService.validate) et cree un BROUILLON pour le client du jeton ;</li>
 *   <li>confirm : seulement depuis un message POSTERIEUR a celui du brouillon (le client a vu le recapitulatif),
 *       transforme le brouillon en demande (canal Web) et renvoie sa reference.</li>
 * </ol>
 * Le clientId est toujours celui resolu a partir du jeton de l'utilisateur (WebIdentityResolver) par l'appelant.
 */
@Service
public class WebCreditDraftService {

    private final WebCreditDraftRepository drafts;
    private final CreditRequestService credits;
    private final TelegramRules rules;
    private final Clock clock;

    public WebCreditDraftService(WebCreditDraftRepository drafts, CreditRequestService credits, TelegramRules rules,
                                 Clock clock) {
        this.drafts = drafts;
        this.credits = credits;
        this.rules = rules;
        this.clock = clock;
    }

    @Transactional
    public DraftView prepare(Long clientId, Long messageId, BigDecimal amount, Integer durationMonths) {
        requireClient(clientId);
        requireMessageId(messageId);
        credits.validate(amount, durationMonths);
        Instant now = clock.instant();
        drafts.deleteByClientId(clientId);
        drafts.flush();
        WebCreditDraft draft = drafts.save(new WebCreditDraft(clientId, amount.setScale(2), durationMonths, messageId,
                now, now.plus(rules.draftTtl())));
        return new DraftView(draft.getAmount(), draft.getDurationMonths(), draft.getExpiresAt());
    }

    /** Pas de rollback sur les refus : un brouillon expire est bien supprime. */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public Confirmation confirm(Long clientId, Long messageId) {
        requireClient(clientId);
        requireMessageId(messageId);
        Instant now = clock.instant();
        WebCreditDraft draft = drafts.findForUpdate(clientId).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.CONFLICT, "Aucun brouillon en cours : préparez d'abord la demande (montant et durée)"));
        if (draft.getConfirmedReference() != null) {
            return new Confirmation(draft.getConfirmedReference(), draft.getAmount(), draft.getDurationMonths(), true);
        }
        if (draft.expiredAt(now)) {
            drafts.delete(draft);
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Le brouillon a expiré sans confirmation : aucune demande n'a été créée, recommencez");
        }
        if (messageId <= draft.getSourceMessageId()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Confirmation refusée : le client doit d'abord voir le récapitulatif puis confirmer "
                            + "explicitement dans un nouveau message");
        }
        CreditRequest created = credits.submit(clientId, draft.getAmount(), draft.getDurationMonths(), Channel.ANGULAR);
        draft.confirmed(created.getReference());
        return new Confirmation(created.getReference(), created.getAmount(), created.getDurationMonths(), false);
    }

    /** Brouillon en attente (ni expire, ni deja confirme) du client ; vide sinon. */
    @Transactional(readOnly = true)
    public Optional<WebCreditDraft> pending(Long clientId) {
        Instant now = clock.instant();
        return drafts.findByClientId(clientId)
                .filter(d -> d.getConfirmedReference() == null && !d.expiredAt(now));
    }

    /** Abandon explicite : le brouillon est supprime, rien n'est cree. Renvoie false s'il n'y en avait pas. */
    @Transactional
    public boolean cancel(Long clientId) {
        requireClient(clientId);
        return drafts.findByClientId(clientId)
                .filter(d -> d.getConfirmedReference() == null)
                .map(d -> {
                    drafts.delete(d);
                    return true;
                })
                .orElse(false);
    }

    @Scheduled(fixedDelayString = "PT5M")
    @Transactional
    public void purgeExpired() {
        drafts.deleteExpired(clock.instant());
    }

    private static void requireClient(Long clientId) {
        if (clientId == null || clientId <= 0) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Client non identifié");
        }
    }

    private static void requireMessageId(Long messageId) {
        if (messageId == null || messageId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "messageId obligatoire");
        }
    }
}
