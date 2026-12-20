package com.ebank.credit.dto;

import java.time.LocalDate;

/**
 * Indicateurs du tableau de bord conseiller, calcules sur les demandes deposees dans la periode.
 * Le delai moyen ne porte que sur les demandes traitees ; il est nul s'il n'y en a aucune.
 */
public record CreditStatsDto(LocalDate from, LocalDate to,
                             long pending, long accepted, long refused, long total,
                             long decidedCount, Double averageDecisionDelayHours,
                             String averageDecisionDelay) {
}
