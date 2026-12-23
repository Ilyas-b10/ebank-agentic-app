package com.ebank.credit.simulation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;

/**
 * Parametres du simulateur (proprietes credit.simulation.*).
 *
 * @param annualRate taux annuel indicatif en pourcentage (ex. 5.5 pour 5,5 %), applique a toutes les simulations
 */
@ConfigurationProperties(prefix = "credit.simulation")
public record SimulationRules(@DefaultValue("5.5") BigDecimal annualRate) {
}
