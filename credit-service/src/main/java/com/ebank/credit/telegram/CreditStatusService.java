package com.ebank.credit.telegram;

import com.ebank.credit.entities.CreditRequest;
import com.ebank.credit.services.CreditRequestService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Suivi des demandes par Telegram (phase 6) : le client est resolu a partir de la liaison du chat, jamais d'un
 * identifiant fourni par le LLM ou par l'utilisateur ; seules ses propres demandes sont renvoyees.
 */
@Service
public class CreditStatusService {

    private final TelegramLinkService links;
    private final CreditRequestService requests;
    private final TelegramRules rules;

    public CreditStatusService(TelegramLinkService links, CreditRequestService requests, TelegramRules rules) {
        this.links = links;
        this.requests = requests;
        this.rules = rules;
    }

    /** Demandes du client relie, de la plus recente a la plus ancienne ; 403 si le chat n'est pas relie. */
    @Transactional(readOnly = true)
    public List<CreditRequest> requestsOfChat(Long chatId) {
        Long clientId = links.clientIdOfChat(chatId).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Compte Telegram non relié : le client doit d'abord lier son compte depuis son espace client EBank"));
        return requests.findByClient(clientId);
    }

    /** Texte fixe envoye tel quel au client par le bot. */
    @Transactional(readOnly = true)
    public String statusText(Long chatId) {
        return CreditStatusFormatter.format(requestsOfChat(chatId), rules.zone());
    }
}
