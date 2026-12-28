package com.ebank.credit.dto;

import com.ebank.credit.enums.Decision;

/** Decision du conseiller ; le motif est obligatoire, pour une acceptation comme pour un refus. */
public record DecisionRequest(Decision decision, String reason) {
}
