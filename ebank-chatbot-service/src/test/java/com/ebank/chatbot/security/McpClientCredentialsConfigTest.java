package com.ebank.chatbot.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;

/**
 * Le filtre MCP ne doit ajouter le jeton Keycloak qu'aux serveurs MCP : jamais a Groq/OpenAI (regression : la cle
 * Groq etait remplacee par le jeton Keycloak sur les reponses en streaming, d'ou un 401 Groq).
 */
class McpClientCredentialsConfigTest {

    private static final String KEYCLOAK_TOKEN = "keycloak-test-token";
    private static final String GROQ_KEY = "groq-test-key";

    private final Set<String> mcpOrigins =
            McpClientCredentialsConfig.origins(List.of("http://localhost:8081", "http://localhost:8082"));
    private final AtomicInteger tokenCalls = new AtomicInteger();
    private final ExchangeFilterFunction filter = McpClientCredentialsConfig.mcpBearerFilter(mcpOrigins, () -> {
        tokenCalls.incrementAndGet();
        return KEYCLOAK_TOKEN;
    });

    @Test
    void groqRequestKeepsItsOwnApiKey() {
        ClientRequest sent = exchange(request("https://api.groq.com/openai/v1/chat/completions", GROQ_KEY));

        assertThat(sent.headers().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + GROQ_KEY);
        assertThat(tokenCalls).hasValue(0);
    }

    @Test
    void foreignHostWithoutAuthorizationGetsNoKeycloakToken() {
        ClientRequest sent = exchange(request("https://example.org/anything", null));

        assertThat(sent.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
        assertThat(tokenCalls).hasValue(0);
    }

    @Test
    void mcpSseAndMessageRequestsGetKeycloakToken() {
        for (String url : List.of("http://localhost:8081/sse", "http://localhost:8082/mcp/message?sessionId=x")) {
            ClientRequest sent = exchange(request(url, null));
            assertThat(sent.headers().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + KEYCLOAK_TOKEN);
        }
        assertThat(tokenCalls).hasValue(2);
    }

    @Test
    void sameHostOnAnotherPortIsNotMcp() {
        ClientRequest sent = exchange(request("http://localhost:9999/sse", null));

        assertThat(sent.headers().containsKey(HttpHeaders.AUTHORIZATION)).isFalse();
    }

    @Test
    void existingAuthorizationOnMcpOriginIsNotReplaced() {
        ClientRequest sent = exchange(request("http://localhost:8081/sse", "already-set"));

        assertThat(sent.headers().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer already-set");
        assertThat(tokenCalls).hasValue(0);
    }

    @Test
    void originNormalizesDefaultPortsAndCase() {
        assertThat(McpClientCredentialsConfig.origin(URI.create("https://API.groq.com/openai")))
                .isEqualTo("https://api.groq.com:443");
        assertThat(McpClientCredentialsConfig.origin(URI.create("http://localhost/sse")))
                .isEqualTo("http://localhost:80");
    }

    private ClientRequest exchange(ClientRequest request) {
        AtomicReference<ClientRequest> captured = new AtomicReference<>();
        ExchangeFunction next = r -> {
            captured.set(r);
            return Mono.just(ClientResponse.create(HttpStatus.OK).build());
        };
        filter.filter(request, next).block();
        return captured.get();
    }

    private static ClientRequest request(String url, String bearer) {
        ClientRequest.Builder builder = ClientRequest.create(HttpMethod.GET, URI.create(url));
        if (bearer != null) {
            builder.headers(h -> h.setBearerAuth(bearer));
        }
        return builder.build();
    }
}
