package com.ebank.credit.security;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Controle d'acces par role (remplace par @PreAuthorize en phase 2). 401 sans identite, 403 si le role ne convient pas. */
@Component
public class AccessGuard {

    private final CurrentUserProvider provider;

    public AccessGuard(CurrentUserProvider provider) {
        this.provider = provider;
    }

    public CurrentUser require(Role role) {
        CurrentUser user = provider.current()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentification requise"));
        if (user.role() != role) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Acces reserve au role " + role);
        }
        return user;
    }
}
