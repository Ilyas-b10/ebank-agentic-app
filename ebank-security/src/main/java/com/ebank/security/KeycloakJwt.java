package com.ebank.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Conversion d'un JWT Keycloak en authentification Spring :
 * - les roles de realm (claim realm_access.roles) deviennent ROLE_CLIENT, ROLE_CONSEILLER, ROLE_SERVICE ;
 * - le nom de l'utilisateur est le claim preferred_username (client1, conseiller1...).
 */
public final class KeycloakJwt {

    public static final String USERNAME_CLAIM = "preferred_username";

    private KeycloakJwt() {
    }

    public static JwtAuthenticationConverter authenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(KeycloakJwt::realmRoles);
        converter.setPrincipalClaimName(USERNAME_CLAIM);
        return converter;
    }

    /** Pour un service reactif (gateway) : meme conversion, enveloppee par ReactiveJwtAuthenticationConverterAdapter. */
    public static Converter<Jwt, AbstractAuthenticationToken> converter() {
        return authenticationConverter();
    }

    public static Collection<GrantedAuthority> realmRoles(Jwt jwt) {
        Object realmAccess = jwt.getClaims().get("realm_access");
        if (!(realmAccess instanceof Map<?, ?> map) || !(map.get("roles") instanceof Collection<?> roles)) {
            return List.of();
        }
        return roles.stream()
                .filter(String.class::isInstance)
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
                .toList();
    }
}
