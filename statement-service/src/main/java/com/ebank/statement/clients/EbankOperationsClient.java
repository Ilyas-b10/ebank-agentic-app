package com.ebank.statement.clients;

import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.time.YearMonth;

/**
 * Lecture des operations dans ebank-service (REST, resolu via Eureka) avec le jeton client credentials de
 * statement-service (role SERVICE) : le job s'execute aussi sans utilisateur connecte (planification mensuelle).
 */
@Component
public class EbankOperationsClient {

    static final String REGISTRATION_ID = "statement-service";
    private static final String EBANK_SERVICE = "ebank-service";

    private final LoadBalancerClient loadBalancer;
    private final OAuth2AuthorizedClientManager clientManager;
    private final RestClient restClient = RestClient.builder()
            .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(ClientHttpRequestFactorySettings.defaults()
                    .withConnectTimeout(Duration.ofSeconds(5)).withReadTimeout(Duration.ofSeconds(30))))
            .build();

    public EbankOperationsClient(LoadBalancerClient loadBalancer, OAuth2AuthorizedClientManager clientManager) {
        this.loadBalancer = loadBalancer;
        this.clientManager = clientManager;
    }

    /** Une page de comptes ayant au moins une operation dans le mois. */
    public MonthlyActivity.Page monthlyActivity(YearMonth month, int page, int size) {
        ServiceInstance instance = loadBalancer.choose(EBANK_SERVICE);
        if (instance == null) {
            throw new IllegalStateException(EBANK_SERVICE + " absent d'Eureka");
        }
        URI uri = UriComponentsBuilder.fromUri(instance.getUri()).path("/api/monthly-activity")
                .queryParam("month", month).queryParam("page", page).queryParam("size", size).build().toUri();
        MonthlyActivity.Page body = restClient.get().uri(uri).headers(h -> h.setBearerAuth(token()))
                .retrieve().body(MonthlyActivity.Page.class);
        if (body == null) {
            throw new IllegalStateException("Reponse vide d'" + EBANK_SERVICE);
        }
        return body;
    }

    private String token() {
        OAuth2AuthorizedClient client = clientManager.authorize(OAuth2AuthorizeRequest
                .withClientRegistrationId(REGISTRATION_ID).principal(REGISTRATION_ID).build());
        if (client == null) {
            throw new IllegalStateException("Jeton de statement-service indisponible");
        }
        return client.getAccessToken().getTokenValue();
    }
}
