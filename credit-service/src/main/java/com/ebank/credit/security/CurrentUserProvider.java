package com.ebank.credit.security;

import java.util.Optional;

/**
 * Source unique de l'identite de l'appelant. Phase 1 : en-tetes de developpement (profil dev).
 * Phase 2 : jeton JWT Keycloak. Le reste du service ne depend que de cette interface.
 */
public interface CurrentUserProvider {

    Optional<CurrentUser> current();
}
