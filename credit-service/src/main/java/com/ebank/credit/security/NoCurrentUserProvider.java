package com.ebank.credit.security;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Hors profil dev, tant que l'authentification JWT n'est pas branchee (phase 2) : personne n'est authentifie. */
@Component
@Profile("!dev")
public class NoCurrentUserProvider implements CurrentUserProvider {

    @Override
    public Optional<CurrentUser> current() {
        return Optional.empty();
    }
}
