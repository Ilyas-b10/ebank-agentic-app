package com.ebank.credit.security;

import com.ebank.credit.clients.CustomerClient;
import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Identite du client : uniquement le JWT. Le compte Keycloak (preferred_username) est traduit en clientId
 * customer-service via GET /api/customers/me, appele avec le jeton de l'utilisateur. Le resultat est mis en cache.
 * Aucun identifiant fourni par l'appelant (corps, en-tete, parametre) n'est jamais pris en compte.
 */
@Component
public class CurrentClientResolver {

    private final CustomerClient customerClient;
    private final Map<String, Long> cache = new ConcurrentHashMap<>();

    public CurrentClientResolver(CustomerClient customerClient) {
        this.customerClient = customerClient;
    }

    public Long clientId(Authentication authentication) {
        String username = authentication.getName();
        Long cached = cache.get(username);
        if (cached != null) {
            return cached;
        }
        try {
            Long id = customerClient.me().id();
            cache.put(username, id);
            return id;
        } catch (FeignException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Aucun client n'est relie au compte " + username);
        } catch (FeignException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "customer-service indisponible : identite du client impossible a verifier");
        }
    }
}
