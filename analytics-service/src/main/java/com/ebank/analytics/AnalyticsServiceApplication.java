package com.ebank.analytics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * analytics-service (port 8085) : consomme les OperationEvent publies par ebank-service dans Kafka et calcule
 * avec Kafka Streams, par compte et par fenetre de temps, le nombre d'operations et les montants cumules des
 * debits et des credits (detail depots / retraits / virements). Indicateurs exposes en REST et en SSE.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AnalyticsServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AnalyticsServiceApplication.class, args);
    }
}
