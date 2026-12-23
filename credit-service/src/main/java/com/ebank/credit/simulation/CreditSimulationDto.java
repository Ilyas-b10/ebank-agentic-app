package com.ebank.credit.simulation;

import java.math.BigDecimal;

/**
 * Resultat d'une simulation (indicatif, rien n'est enregistre).
 *
 * @param annualRate     taux annuel applique, en pourcentage
 * @param monthlyPayment mensualite constante, arrondie au centime
 * @param totalRepaid    total rembourse = mensualite x duree
 * @param totalCost      cout total du credit (interets) = total rembourse - montant
 */
public record CreditSimulationDto(BigDecimal amount, int durationMonths, BigDecimal annualRate,
                                  BigDecimal monthlyPayment, BigDecimal totalRepaid, BigDecimal totalCost) {
}
