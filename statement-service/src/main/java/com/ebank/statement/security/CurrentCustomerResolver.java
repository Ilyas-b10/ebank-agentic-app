package com.ebank.statement.security;

import com.ebank.statement.clients.CustomerClient;
import com.ebank.statement.clients.CustomerClient.LinkedCustomer;
import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Identite du client : uniquement le JWT (meme principe que credit-service et ebank-service). Le compte Keycloak est
 * traduit en client par GET /api/customers/me, appele avec le jeton de l'utilisateur. Aucun identifiant client fourni
 * par l'appelant n'est pris en compte.
 */
@Component
public class CurrentCustomerResolver {

    private final CustomerClient customerClient;
    private final Map<String, LinkedCustomer> cache = new ConcurrentHashMap<>();

    public CurrentCustomerResolver(CustomerClient customerClient) {
        this.customerClient = customerClient;
    }

    public LinkedCustomer customer(Authentication authentication) {
        String username = authentication.getName();
        LinkedCustomer cached = cache.get(username);
        if (cached != null) {
            return cached;
        }
        LinkedCustomer me;
        try {
            me = customerClient.me();
        } catch (FeignException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Aucun client n'est relié au compte " + username);
        } catch (FeignException e) {
            throw unavailable();
        }
        if (me == null || me.id() == null) {
            throw unavailable();
        }
        cache.put(username, me);
        return me;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "customer-service indisponible : identité du client impossible à vérifier");
    }
}
