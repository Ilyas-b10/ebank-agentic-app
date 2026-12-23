package com.ebank.account.security;

import com.ebank.account.clients.CustomerRestClient;
import com.ebank.account.model.Customer;
import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Identite du client connecte : uniquement le JWT (meme principe que credit-service). Le compte Keycloak
 * (preferred_username) est traduit en customerId par GET /api/customers/me, appele avec le jeton de l'utilisateur
 * (FeignTokenInterceptor le propage). Le resultat est mis en cache par compte Keycloak.
 * Aucun identifiant fourni par l'appelant (corps, en-tete, parametre) n'est jamais pris en compte.
 */
@Component
public class CurrentCustomerResolver {

    private final CustomerRestClient customerClient;
    private final Map<String, Long> cache = new ConcurrentHashMap<>();

    public CurrentCustomerResolver(CustomerRestClient customerClient) {
        this.customerClient = customerClient;
    }

    public Long customerId(Authentication authentication) {
        String username = authentication.getName();
        Long cached = cache.get(username);
        if (cached != null) {
            return cached;
        }
        Customer me;
        try {
            me = customerClient.me();
        } catch (FeignException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Aucun client n'est relié au compte " + username);
        } catch (FeignException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "customer-service indisponible : identité du client impossible à vérifier");
        }
        if (me == null || me.getId() == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "customer-service indisponible : identité du client impossible à vérifier");
        }
        cache.put(username, me.getId());
        return me.getId();
    }
}
