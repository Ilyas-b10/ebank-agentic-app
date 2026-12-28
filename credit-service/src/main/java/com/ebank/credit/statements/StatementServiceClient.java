package com.ebank.credit.statements;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

/**
 * Consultation REST de statement-service (resolu via Eureka) avec le jeton client credentials de credit-service.
 * Le client est toujours celui que credit-service a resolu (chat relie ou jeton web), jamais une valeur du LLM.
 */
@Component
public class StatementServiceClient {

    /** Releve mensuel d'un compte (month : AAAA-MM). */
    public record Statement(Long id, String accountId, String accountType, String currency, String month,
                            BigDecimal openingBalance, BigDecimal closingBalance, BigDecimal totalDebit,
                            BigDecimal totalCredit, int operationCount) {
    }

    private static final Logger log = LoggerFactory.getLogger(StatementServiceClient.class);
    static final String REGISTRATION_ID = "credit-service";

    private final LoadBalancerClient loadBalancer;
    private final OAuth2AuthorizedClientManager clientManager;
    private final RestClient restClient;

    public StatementServiceClient(LoadBalancerClient loadBalancer, OAuth2AuthorizedClientManager clientManager) {
        this.loadBalancer = loadBalancer;
        this.clientManager = clientManager;
        SimpleClientHttpRequestFactory http = new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Duration.ofSeconds(5));
        http.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder().requestFactory(http).build();
    }

    /** Releves d'un client, du plus recent au plus ancien ; 503 si statement-service est indisponible. */
    public List<Statement> ofCustomer(Long customerId) {
        try {
            ServiceInstance instance = loadBalancer.choose("statement-service");
            OAuth2AuthorizedClient client = clientManager.authorize(OAuth2AuthorizeRequest
                    .withClientRegistrationId(REGISTRATION_ID).principal(REGISTRATION_ID).build());
            if (instance == null || client == null) {
                log.warn("Releves indisponibles : {}", instance == null ? "statement-service absent d'Eureka" : "jeton de service absent");
                throw unavailable(null);
            }
            Statement[] body = restClient.get()
                    .uri(instance.getUri().resolve("/api/statements/customers/" + customerId))
                    .headers(h -> h.setBearerAuth(client.getAccessToken().getTokenValue()))
                    .retrieve().body(Statement[].class);
            return body == null ? List.of() : List.of(body);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("Releves indisponibles : {}", e.getMessage());
            throw unavailable(e);
        }
    }

    private static ResponseStatusException unavailable(Throwable cause) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Service des relevés momentanément indisponible", cause);
    }
}
