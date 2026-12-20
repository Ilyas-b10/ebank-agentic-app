package com.ebank.chatbot.security;

import java.net.URI;
import java.util.Collection;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import org.springframework.ai.mcp.client.autoconfigure.properties.McpSseClientProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.reactive.function.client.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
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
 * <p>
 * Ce WebClient.Builder est PARTAGE : Spring AI s'en sert aussi pour le client OpenAI/Groq (reponses en streaming).
 * Le filtre n'agit donc que sur les origines des serveurs MCP configurees
 * (spring.ai.mcp.client.sse.connections.*.url) et ne remplace jamais un en-tete Authorization deja present :
 * sinon la cle Groq serait ecrasee par le jeton Keycloak (401 Groq).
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
    WebClientCustomizer mcpBearerTokenCustomizer(OAuth2AuthorizedClientManager mcpAuthorizedClientManager,
                                                 ObjectProvider<McpSseClientProperties> mcpSseProperties) {
        // Absent si spring.ai.mcp.client.enabled=false : aucune origine MCP, le filtre ne touche alors a rien.
        McpSseClientProperties props = mcpSseProperties.getIfAvailable(McpSseClientProperties::new);
        Set<String> mcpOrigins = origins(props.getConnections().values().stream()
                .map(McpSseClientProperties.SseParameters::url).toList());
        ExchangeFilterFunction bearer = mcpBearerFilter(mcpOrigins, () -> mcpAuthorizedClientManager
                .authorize(OAuth2AuthorizeRequest.withClientRegistrationId(REGISTRATION_ID)
                        .principal(REGISTRATION_ID).build())
                .getAccessToken().getTokenValue());
        return builder -> builder.filter(bearer);
    }

    /** Ajoute le jeton seulement vers une origine MCP, et seulement si aucun en-tete Authorization n'est present. */
    static ExchangeFilterFunction mcpBearerFilter(Set<String> mcpOrigins, Callable<String> tokenSupplier) {
        return (request, next) -> {
            if (!mcpOrigins.contains(origin(request.url()))
                    || request.headers().containsKey(HttpHeaders.AUTHORIZATION)) {
                return next.exchange(request);
            }
            return Mono.fromCallable(tokenSupplier)
                    .subscribeOn(Schedulers.boundedElastic())
                    .map(token -> ClientRequest.from(request).headers(h -> h.setBearerAuth(token)).build())
                    .flatMap(next::exchange);
        };
    }

    static Set<String> origins(Collection<String> urls) {
        return urls.stream().map(URI::create).map(McpClientCredentialsConfig::origin).collect(Collectors.toSet());
    }

    /** scheme://host:port, avec le port par defaut explicite et l'hote en minuscules. */
    static String origin(URI uri) {
        String scheme = uri.getScheme() == null ? "http" : uri.getScheme().toLowerCase();
        int port = uri.getPort() != -1 ? uri.getPort() : ("https".equals(scheme) ? 443 : 80);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        return scheme + "://" + host + ":" + port;
    }
}
