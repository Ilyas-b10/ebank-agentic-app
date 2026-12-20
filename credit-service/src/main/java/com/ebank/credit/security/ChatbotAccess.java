package com.ebank.credit.security;

import com.ebank.credit.telegram.TelegramRules;
import com.ebank.security.Roles;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * Seul le chatbot (compte de service du client Keycloak ebank-chatbot : role SERVICE ET claim azp) peut appeler
 * les outils MCP et les endpoints du bot. Le compte de service d'ebank-service, qui a aussi le role SERVICE, est refuse.
 */
@Component("chatbotAccess")
public class ChatbotAccess implements AuthorizationManager<RequestAuthorizationContext> {

    private static final String ROLE_SERVICE = "ROLE_" + Roles.SERVICE;

    private final String chatbotClientId;

    public ChatbotAccess(TelegramRules rules) {
        this.chatbotClientId = rules.chatbotClientId();
    }

    /** Utilisable dans @PreAuthorize("@chatbotAccess.isChatbot(authentication)"). */
    public boolean isChatbot(Authentication authentication) {
        return authentication instanceof JwtAuthenticationToken jwt
                && jwt.isAuthenticated()
                && jwt.getAuthorities().stream().anyMatch(a -> ROLE_SERVICE.equals(a.getAuthority()))
                && chatbotClientId.equals(jwt.getToken().getClaimAsString("azp"));
    }

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        return new AuthorizationDecision(isChatbot(authentication.get()));
    }
}
