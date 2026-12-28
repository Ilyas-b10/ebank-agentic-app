package com.ebank.credit.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Identite web des outils MCP : le jeton de l'utilisateur est verifie et le client resolu A PARTIR DE CE JETON. */
class WebIdentityResolverTest {

    final JwtDecoder decoder = mock(JwtDecoder.class);
    final CurrentClientResolver clients = mock(CurrentClientResolver.class);
    final WebIdentityResolver resolver = new WebIdentityResolver(decoder, clients);

    static Jwt jwt(String token, String username, String... roles) {
        return Jwt.withTokenValue(token).header("alg", "RS256")
                .claim("preferred_username", username)
                .claim("realm_access", Map.of("roles", List.of(roles)))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void clientIsResolvedWithTheUsersOwnTokenThenTheContextIsRestored() {
        Authentication chatbot = new TestingAuthenticationToken("ebank-chatbot", null, "ROLE_SERVICE");
        SecurityContextHolder.getContext().setAuthentication(chatbot);
        when(decoder.decode("tok")).thenReturn(jwt("tok", "client1", "CLIENT"));
        AtomicReference<Authentication> seenDuringResolution = new AtomicReference<>();
        when(clients.clientId(any())).thenAnswer(i -> {
            seenDuringResolution.set(SecurityContextHolder.getContext().getAuthentication());
            return 1L;
        });

        assertThat(resolver.clientId("tok")).isEqualTo(1L);

        assertThat(seenDuringResolution.get()).isInstanceOfSatisfying(JwtAuthenticationToken.class, a -> {
            assertThat(a.getName()).isEqualTo("client1");
            assertThat(a.getToken().getTokenValue()).isEqualTo("tok");
        });
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(chatbot);
    }

    @Test
    void invalidOrExpiredTokenIs401() {
        when(decoder.decode("bad")).thenThrow(new BadJwtException("signature"));

        assertStatus("bad", HttpStatus.UNAUTHORIZED);
        assertStatus(" ", HttpStatus.UNAUTHORIZED);
        assertStatus(null, HttpStatus.UNAUTHORIZED);
        verify(clients, never()).clientId(any());
    }

    @Test
    void tokenWithoutTheClientRoleIs403() {
        when(decoder.decode("advisor")).thenReturn(jwt("advisor", "conseiller1", "CONSEILLER"));
        when(decoder.decode("service")).thenReturn(jwt("service", "service-account-ebank-chatbot", "SERVICE"));

        assertStatus("advisor", HttpStatus.FORBIDDEN);
        assertStatus("service", HttpStatus.FORBIDDEN);
        verify(clients, never()).clientId(any());
    }

    private void assertStatus(String token, HttpStatus status) {
        assertThatThrownBy(() -> resolver.clientId(token)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(status));
    }
}
