package com.ebank.chatbot.web;

import com.ebank.chatbot.agents.EbankAiAgent;
import com.ebank.chatbot.webclient.WebClientAgent;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import static com.ebank.security.Roles.CONSEILLER;

/**
 * Assistant IA du frontend.
 * <ul>
 *   <li>CONSEILLER : agent conseiller (outils customer-service et ebank-service), inchange, y compris le streaming ;</li>
 *   <li>CLIENT : assistant de l'espace client (WebClientAgent), dont les outils ne voient que les donnees du client
 *       du jeton. Reponse non streamee : recapitulatif, confirmation et reference sont produits par le code.</li>
 * </ul>
 * Un compte qui aurait les deux roles est traite comme conseiller. L'identite du client vient uniquement du jeton.
 */
@RestController
@RequestMapping("/api/chat")
public class ChatRestController {

    private static final String DEFAULT_CONVERSATION_ID = "rest-default";
    private static final String ROLE_CONSEILLER = "ROLE_" + CONSEILLER;

    private final EbankAiAgent ebankAiAgent;
    private final WebClientAgent webClientAgent;

    public ChatRestController(EbankAiAgent ebankAiAgent, WebClientAgent webClientAgent) {
        this.ebankAiAgent = ebankAiAgent;
        this.webClientAgent = webClientAgent;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('CONSEILLER', 'CLIENT')")
    public ChatResponse chat(@RequestParam("query") String query,
                             @RequestParam(value = "conversationId", defaultValue = DEFAULT_CONVERSATION_ID)
                             String conversationId,
                             Authentication authentication) {
        return answer(query, conversationId, authentication);
    }

    /**
     * Reponse en streaming (texte brut envoye par morceaux, transfert "chunked"), conseiller uniquement.
     * Exemple : GET /api/chat/stream?query=Liste%20des%20clients&conversationId=abc
     */
    @GetMapping(value = "/stream", produces = "text/plain;charset=UTF-8")
    @PreAuthorize("hasRole('CONSEILLER')")
    public Flux<String> stream(@RequestParam("query") String query,
                               @RequestParam(value = "conversationId", defaultValue = DEFAULT_CONVERSATION_ID)
                               String conversationId) {
        return ebankAiAgent.stream(query, advisorConversation(conversationId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('CONSEILLER', 'CLIENT')")
    public ChatResponse chat(@RequestBody ChatRequest request, Authentication authentication) {
        String conversationId = (request.getConversationId() == null || request.getConversationId().isBlank())
                ? DEFAULT_CONVERSATION_ID
                : request.getConversationId();
        return answer(request.getQuery(), conversationId, authentication);
    }

    /** CLIENT : oublie une conversation de l'assistant (bouton « Nouvelle conversation »). */
    @DeleteMapping
    @PreAuthorize("hasRole('CLIENT')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void forget(@RequestParam(value = "conversationId", defaultValue = DEFAULT_CONVERSATION_ID) String conversationId,
                       Authentication authentication) {
        webClientAgent.forget(username(authentication), conversationId);
    }

    private ChatResponse answer(String query, String conversationId, Authentication authentication) {
        if (isAdvisor(authentication)) {
            String id = advisorConversation(conversationId);
            return new ChatResponse(id, ebankAiAgent.chat(query, id));
        }
        if (query == null || query.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message vide");
        }
        if (!(authentication instanceof JwtAuthenticationToken jwt)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Jeton manquant");
        }
        WebClientAgent.Reply reply = webClientAgent.reply(username(jwt), jwt.getToken().getTokenValue(),
                conversationId, query);
        return new ClientChatResponse(conversationId, reply.text(),
                reply.draft() == null ? null : new ClientChatResponse.Draft(reply.draft().amount(),
                        reply.draft().durationMonths()),
                reply.reference());
    }

    /** Compte Keycloak du jeton (claim preferred_username), qui cloisonne la memoire de l'assistant client. */
    static String username(Authentication authentication) {
        if (authentication instanceof JwtAuthenticationToken jwt) {
            String username = jwt.getToken().getClaimAsString(com.ebank.security.KeycloakJwt.USERNAME_CLAIM);
            if (username != null && !username.isBlank()) {
                return username;
            }
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Jeton sans compte utilisateur");
    }

    private static boolean isAdvisor(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(a -> ROLE_CONSEILLER.equals(a.getAuthority()));
    }

    /** Les conversations des clients (web, Telegram) ne sont jamais reprises par l'agent conseiller. */
    static String advisorConversation(String conversationId) {
        return conversationId.startsWith("web-client-") || conversationId.startsWith("telegram-client-")
                ? "conseiller-" + conversationId
                : conversationId;
    }
}
