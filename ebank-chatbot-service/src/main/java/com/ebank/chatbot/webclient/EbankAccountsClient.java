package com.ebank.chatbot.webclient;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

/**
 * Espace client d'ebank-service (/api/accounts/me) appele AVEC LE JETON DE L'UTILISATEUR (relais du jeton Angular) :
 * ebank-service resout lui-meme le client a partir du jeton et repond 404 pour le compte d'un autre client.
 * Le chatbot n'utilise jamais son compte de service pour ces donnees.
 */
@Component
public class EbankAccountsClient {

    /** Compte inexistant ou d'un autre client (404 d'ebank-service). */
    public static class AccountNotFoundException extends RuntimeException {
        public AccountNotFoundException() {
            super("compte introuvable parmi les comptes du client");
        }
    }

    private final LoadBalancerClient loadBalancer;
    private final String serviceId;
    private final RestClient restClient = RestClient.create();

    public EbankAccountsClient(LoadBalancerClient loadBalancer,
                               @Value("${ebank.ebank-service.id:ebank-service}") String serviceId) {
        this.loadBalancer = loadBalancer;
        this.serviceId = serviceId;
    }

    /** GET /api/accounts/me : comptes, soldes et solde total du titulaire du jeton. */
    public JsonNode myAccounts(String userToken) {
        return get(userToken, base().path("/api/accounts/me").build().toUri());
    }

    /** GET /api/accounts/me/{id}?type= : un compte du titulaire du jeton et son historique. */
    public JsonNode myAccount(String userToken, String accountId, String type) {
        UriComponentsBuilder uri = base().path("/api/accounts/me/{id}");
        if (type != null) {
            uri.queryParam("type", type);
        }
        try {
            return get(userToken, uri.buildAndExpand(accountId).encode().toUri());
        } catch (HttpClientErrorException.NotFound e) {
            throw new AccountNotFoundException();
        }
    }

    private JsonNode get(String userToken, URI uri) {
        return restClient.get().uri(uri).headers(h -> h.setBearerAuth(userToken)).retrieve().body(JsonNode.class);
    }

    private UriComponentsBuilder base() {
        ServiceInstance instance = loadBalancer.choose(serviceId);
        if (instance == null) {
            throw new IllegalStateException(serviceId + " absent d'Eureka");
        }
        return UriComponentsBuilder.fromUri(instance.getUri());
    }
}
