package com.ebank.credit.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/**
 * TEMPORAIRE (phase 1, profil dev uniquement) : lit l'identite dans X-Debug-Role et X-Debug-Client-Id.
 * Remplace en phase 2 par l'identite issue du jeton JWT.
 */
@Component
@Profile("dev")
public class DevHeaderCurrentUserProvider implements CurrentUserProvider {

    static final String ROLE_HEADER = "X-Debug-Role";
    static final String CLIENT_HEADER = "X-Debug-Client-Id";

    @Override
    public Optional<CurrentUser> current() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return Optional.empty();
        }
        HttpServletRequest request = attributes.getRequest();
        Role role;
        try {
            String rawRole = request.getHeader(ROLE_HEADER);
            if (rawRole == null) {
                return Optional.empty();
            }
            role = Role.valueOf(rawRole.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (role == Role.CONSEILLER) {
            return Optional.of(new CurrentUser("dev-conseiller", role, null));
        }
        String rawClientId = request.getHeader(CLIENT_HEADER);
        try {
            long clientId = Long.parseLong(rawClientId == null ? "" : rawClientId.trim());
            return clientId > 0 ? Optional.of(new CurrentUser("dev-client-" + clientId, role, clientId))
                    : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
