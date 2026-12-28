package com.ebank.chatbot.credit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.util.Map;

/**
 * Appels REST du bot vers credit-service (resolu via Eureka), avec le jeton client credentials du chatbot
 * (role SERVICE, azp ebank-chatbot). Le chatId vient toujours du message Telegram lu par le code du bot.
 * <p>
 * Le RestClient est construit ici, sans bean RestClient.Builder @LoadBalanced : un tel bean serait aussi pris par le
 * client OpenAI/Groq de Spring AI.
 */
@Component
public class CreditServiceClient {

    /** Resultat de /lier CODE. */
    public sealed interface LinkOutcome {
        record Linked() implements LinkOutcome { }
        record Rejected(String reason) implements LinkOutcome { }
        record TooManyAttempts(String reason) implements LinkOutcome { }
    }

    /** Brouillon en attente de confirmation (sourceMessageId : message_id Telegram qui l'a produit). */
    public record PendingDraft(java.math.BigDecimal amount, int durationMonths, long sourceMessageId) {
    }

    /** credit-service injoignable ou reponse inattendue : le bot ne doit alors rien supposer. */
    public static class CreditServiceUnavailableException extends RuntimeException {
        public CreditServiceUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final String REGISTRATION_ID = "ebank-chatbot";

    private final LoadBalancerClient loadBalancer;
    private final OAuth2AuthorizedClientManager clientManager;
    private final String serviceId;
    private final RestClient restClient = RestClient.create();
    private final ObjectMapper json = new ObjectMapper();

    public CreditServiceClient(LoadBalancerClient loadBalancer, OAuth2AuthorizedClientManager clientManager,
                               @Value("${ebank.credit-service.id:credit-service}") String serviceId) {
        this.loadBalancer = loadBalancer;
        this.clientManager = clientManager;
        this.serviceId = serviceId;
    }

    /** Le chat est-il relie a un client ? */
    public boolean isLinked(long chatId) {
        try {
            JsonNode body = restClient.get()
                    .uri(uri("/api/telegram/links/" + chatId))
                    .headers(h -> h.setBearerAuth(token()))
                    .retrieve()
                    .body(JsonNode.class);
            return body != null && body.path("linked").asBoolean(false);
        } catch (CreditServiceUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new CreditServiceUnavailableException("Etat de liaison indisponible", e);
        }
    }

    /** Brouillon en attente pour ce chat, vide s'il n'y en a pas (ou si le chat n'est pas relie). */
    public java.util.Optional<PendingDraft> pendingDraft(long chatId) {
        try {
            JsonNode body = restClient.get()
                    .uri(uri("/api/telegram/drafts/" + chatId))
                    .headers(h -> h.setBearerAuth(token()))
                    .retrieve()
                    .body(JsonNode.class);
            if (body == null || !body.path("pending").asBoolean(false)) {
                return java.util.Optional.empty();
            }
            return java.util.Optional.of(new PendingDraft(body.path("amount").decimalValue(),
                    body.path("durationMonths").asInt(), body.path("sourceMessageId").asLong()));
        } catch (CreditServiceUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new CreditServiceUnavailableException("Brouillon indisponible", e);
        }
    }

    /**
     * Brouillon web en attente du client connecte a Angular : appel AVEC LE JETON DE L'UTILISATEUR
     * (GET /api/credits/drafts/me, role CLIENT), credit-service resout le client a partir de ce jeton.
     */
    public java.util.Optional<PendingDraft> webPendingDraft(String userToken) {
        try {
            JsonNode body = restClient.get()
                    .uri(uri("/api/credits/drafts/me"))
                    .headers(h -> h.setBearerAuth(userToken))
                    .retrieve()
                    .body(JsonNode.class);
            if (body == null || !body.path("pending").asBoolean(false)) {
                return java.util.Optional.empty();
            }
            return java.util.Optional.of(new PendingDraft(body.path("amount").decimalValue(),
                    body.path("durationMonths").asInt(), body.path("sourceMessageId").asLong()));
        } catch (CreditServiceUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new CreditServiceUnavailableException("Brouillon web indisponible", e);
        }
    }

    /** /lier CODE : relie le chat au client proprietaire du code. */
    public LinkOutcome link(long chatId, String code) {
        try {
            return restClient.post()
                    .uri(uri("/api/telegram/links"))
                    .headers(h -> h.setBearerAuth(token()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chatId", chatId, "code", code))
                    .exchange((request, response) -> {
                        HttpStatusCode status = response.getStatusCode();
                        String message = message(response.getBody().readAllBytes());
                        if (status.is2xxSuccessful()) {
                            return new LinkOutcome.Linked();
                        }
                        if (status.value() == 400) {
                            return new LinkOutcome.Rejected(message);
                        }
                        if (status.value() == 429) {
                            return new LinkOutcome.TooManyAttempts(message);
                        }
                        throw new CreditServiceUnavailableException("Liaison : HTTP " + status.value(), null);
                    });
        } catch (CreditServiceUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new CreditServiceUnavailableException("Liaison impossible", e);
        }
    }

    private URI uri(String path) {
        ServiceInstance instance = loadBalancer.choose(serviceId);
        if (instance == null) {
            throw new CreditServiceUnavailableException(serviceId + " absent d'Eureka", null);
        }
        return instance.getUri().resolve(path);
    }

    private String token() {
        OAuth2AuthorizedClient client = clientManager.authorize(OAuth2AuthorizeRequest
                .withClientRegistrationId(REGISTRATION_ID).principal(REGISTRATION_ID).build());
        if (client == null) {
            throw new CreditServiceUnavailableException("Jeton du chatbot indisponible", null);
        }
        return client.getAccessToken().getTokenValue();
    }

    private String message(byte[] body) {
        try {
            return json.readTree(body).path("message").asText("");
        } catch (Exception e) {
            return "";
        }
    }
}
