package com.ebank.credit.security;

import com.ebank.security.KeycloakJwt;
import com.ebank.security.Roles;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Identite « web » des outils MCP (assistant IA de l'espace client) : le chatbot transmet, hors du LLM, le jeton
 * Keycloak de l'utilisateur connecte a Angular. Ce jeton est verifie ICI comme pour un appel REST (signature,
 * emetteur, expiration via le JwtDecoder du resource server) et doit porter le role CLIENT ; le client est ensuite
 * resolu par CurrentClientResolver (customer-service /me, appele avec CE jeton). Aucun identifiant client fourni
 * par le chatbot ou par le LLM n'est jamais utilise.
 */
@Component
public class WebIdentityResolver {

    private static final String ROLE_CLIENT = "ROLE_" + Roles.CLIENT;

    private final JwtDecoder jwtDecoder;
    private final CurrentClientResolver clients;

    public WebIdentityResolver(JwtDecoder jwtDecoder, CurrentClientResolver clients) {
        this.jwtDecoder = jwtDecoder;
        this.clients = clients;
    }

    /** clientId du titulaire du jeton ; 401 si le jeton est invalide ou expire, 403 s'il n'a pas le role CLIENT. */
    public Long clientId(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session web absente : reconnectez-vous");
        }
        Jwt jwt;
        try {
            jwt = jwtDecoder.decode(accessToken.trim());
        } catch (JwtException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session web invalide ou expirée : reconnectez-vous");
        }
        AbstractAuthenticationToken user = KeycloakJwt.authenticationConverter().convert(jwt);
        if (user == null || user.getAuthorities().stream().noneMatch(a -> ROLE_CLIENT.equals(a.getAuthority()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Réservé aux clients EBank");
        }
        // Le jeton de l'utilisateur (et non celui du chatbot) est propage a customer-service par TokenRelayInterceptor.
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext asUser = SecurityContextHolder.createEmptyContext();
        asUser.setAuthentication(user);
        SecurityContextHolder.setContext(asUser);
        try {
            return clients.clientId(user);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }
}
