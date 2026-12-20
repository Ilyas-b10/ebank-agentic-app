package com.ebank.credit.telegram;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Regles de la liaison Telegram et des brouillons (proprietes credit.telegram.*).
 *
 * @param linkCodeTtl      duree de validite d'un code de liaison
 * @param draftTtl         duree de vie d'un brouillon de demande non confirme
 * @param maxFailures      nombre d'essais de code rates tolere par chat sur la fenetre
 * @param failureWindow    fenetre de comptage des essais rates
 * @param chatbotClientId  client Keycloak autorise a appeler les endpoints du bot et les outils MCP (claim azp)
 * @param zone             fuseau des dates affichees dans le bot (suivi des demandes)
 */
@ConfigurationProperties(prefix = "credit.telegram")
public record TelegramRules(@DefaultValue("10m") Duration linkCodeTtl,
                            @DefaultValue("15m") Duration draftTtl,
                            @DefaultValue("5") int maxFailures,
                            @DefaultValue("15m") Duration failureWindow,
                            @DefaultValue("ebank-chatbot") String chatbotClientId,
                            @DefaultValue("Africa/Casablanca") java.time.ZoneId zone) {
}
