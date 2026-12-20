package com.ebank.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class KeycloakJwtTest {

    private static Jwt jwt(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("t").header("alg", "none");
        claims.forEach(builder::claim);
        return builder.build();
    }

    @Test
    void realmRolesBecomeSpringAuthoritiesAndUsernameIsPrincipal() {
        Jwt token = jwt(Map.of("sub", "uuid-1", "preferred_username", "client1",
                "realm_access", Map.of("roles", List.of("CLIENT", "default-roles-ebank"))));

        var auth = KeycloakJwt.authenticationConverter().convert(token);

        assertThat(auth.getName()).isEqualTo("client1");
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_CLIENT", "ROLE_default-roles-ebank");
    }

    @Test
    void tokenWithoutRealmRolesHasNoAuthority() {
        assertThat(KeycloakJwt.realmRoles(jwt(Map.of("sub", "x")))).isEmpty();
        assertThat(KeycloakJwt.realmRoles(jwt(Map.of("sub", "x", "realm_access", "bad")))).isEmpty();
    }
}
