package com.ebank.credit.assistant;

import com.ebank.credit.dto.TelegramDtos.PendingDraftDto;
import com.ebank.credit.security.CurrentClientResolver;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CLIENT : brouillon en attente de l'assistant IA web. Appele par le chatbot AVEC LE JETON DE L'UTILISATEUR (relais
 * du jeton Angular) : le client est celui du jeton, comme pour /api/credits/me. Le chatbot traite ainsi un « oui » /
 * « non » par le code et affiche les boutons de confirmation.
 */
@RestController
@RequestMapping("/api/credits/drafts")
public class WebDraftController {

    private final WebCreditDraftService drafts;
    private final CurrentClientResolver clients;

    public WebDraftController(WebCreditDraftService drafts, CurrentClientResolver clients) {
        this.drafts = drafts;
        this.clients = clients;
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('CLIENT')")
    public PendingDraftDto myPendingDraft(Authentication authentication) {
        return drafts.pending(clients.clientId(authentication))
                .map(d -> new PendingDraftDto(true, d.getAmount(), d.getDurationMonths(), d.getSourceMessageId(),
                        d.getExpiresAt()))
                .orElse(PendingDraftDto.none());
    }
}
