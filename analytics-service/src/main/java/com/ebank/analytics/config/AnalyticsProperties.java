package com.ebank.analytics.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.time.ZoneId;

/**
 * @param operationsTopic topic des OperationEvent (cle = accountId)
 * @param windowSize      taille des fenetres glissantes fixes (tumbling) de Kafka Streams
 * @param grace           retard accepte pour un evenement arrivant apres la fin de sa fenetre
 * @param retention       duree de conservation des fenetres (= periode maximale interrogeable)
 * @param zone            fuseau des regroupements par jour
 * @param sseTimeout      duree de vie d'une connexion SSE (le navigateur se reconnecte ensuite)
 * @param maxSseClients   nombre maximal de connexions SSE simultanees
 */
@ConfigurationProperties("analytics")
public record AnalyticsProperties(
        @DefaultValue("ebank.operations") String operationsTopic,
        @DefaultValue("1m") Duration windowSize,
        @DefaultValue("1h") Duration grace,
        @DefaultValue("7d") Duration retention,
        @DefaultValue("Africa/Casablanca") ZoneId zone,
        @DefaultValue("30m") Duration sseTimeout,
        @DefaultValue("100") int maxSseClients) {
}
