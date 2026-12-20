package com.ebank.chatbot.security;

import org.springframework.boot.web.reactive.function.client.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Appels MCP du chatbot vers customer-service et ebank-service : CLIENT CREDENTIALS (client Keycloak ebank-chatbot,
 * role SERVICE) plutot que propagation du jeton utilisateur :
 * - la connexion SSE MCP est ouverte au demarrage et partagee : elle n'appartient a aucun utilisateur ;
 * - les bots Telegram et Discord n'ont pas de jeton utilisateur.
 * Le transport MCP WebFlux utilise le WebClient.Builder de Spring Boot : ce filtre y ajoute, a chaque requete
 * (GET /sse et chaque POST /mcp/message), un jeton valide. Le gestionnaire le met en cache et le renouvelle a expiration.
 * Seul le transport MCP utilise WebClient dans ce service (le bot Telegram utilise RestClient).
 */
@Configuration
public class McpClientCredentialsConfig {

    static final String REGISTRATION_ID = "ebank-chatbot";

    @Bean
    OAuth2AuthorizedClientManager mcpAuthorizedClientManager(ClientRegistrationRepository registrations,
                                                             OAuth2AuthorizedClientService clientService) {
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clientService);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        return manager;
    }

    @Bean
    WebClientCustomizer mcpBearerTokenCustomizer(OAuth2AuthorizedClientManager mcpAuthorizedClientManager) {
        ExchangeFilterFunction bearer = (request, next) -> Mono
                .fromCallable(() -> mcpAuthorizedClientManager.authorize(OAuth2AuthorizeRequest
                        .withClientRegistrationId(REGISTRATION_ID).principal(REGISTRATION_ID).build()))
                .subscribeOn(Schedulers.boundedElastic())
                .map(client -> ClientRequest.from(request)
                        .headers(h -> h.setBearerAuth(client.getAccessToken().getTokenValue()))
                        .build())
                .flatMap(next::exchange);
        return builder -> builder.filter(bearer);
    }
}
