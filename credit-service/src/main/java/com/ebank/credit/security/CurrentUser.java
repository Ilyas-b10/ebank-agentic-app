package com.ebank.credit.security;

/**
 * Utilisateur authentifie, tel que le serveur l'a etabli.
 * clientId est l'identifiant customer-service (renseigne pour le role CLIENT).
 */
public record CurrentUser(String username, Role role, Long clientId) {
}
