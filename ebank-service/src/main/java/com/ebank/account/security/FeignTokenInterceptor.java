package com.ebank.account.security;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Jeton ajoute aux appels Feign (ebank-service -> customer-service) :
 * 1. requete authentifiee : on PROPAGE le jeton de l'appelant (conseiller, ou compte de service du chatbot
 *    pour un outil MCP) : customer-service applique ses regles a la vraie identite ;
 * 2. sinon (aucun jeton dans le thread courant) : jeton CLIENT CREDENTIALS d'ebank-service (role SERVICE).
 */
@Component
public class FeignTokenInterceptor implements RequestInterceptor {

    static final String REGISTRATION_ID = "ebank-service";
    private static final Logger log = LoggerFactory.getLogger(FeignTokenInterceptor.class);

    private final OAuth2AuthorizedClientManager clientManager;

    public FeignTokenInterceptor(OAuth2AuthorizedClientManager clientManager) {
        this.clientManager = clientManager;
    }

    @Override
    public void apply(RequestTemplate template) {
        Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (current instanceof JwtAuthenticationToken jwt) {
            template.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.getToken().getTokenValue());
            return;
        }
        try {
            OAuth2AuthorizedClient client = clientManager.authorize(OAuth2AuthorizeRequest
                    .withClientRegistrationId(REGISTRATION_ID).principal(REGISTRATION_ID).build());
            if (client != null) {
                template.header(HttpHeaders.AUTHORIZATION, "Bearer " + client.getAccessToken().getTokenValue());
            }
        } catch (RuntimeException e) {
            // customer-service repondra 401 : le circuit breaker applique alors son fallback
            log.warn("Jeton client credentials indisponible pour {} : {}", REGISTRATION_ID, e.getMessage());
        }
    }
}
