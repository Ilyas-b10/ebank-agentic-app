package com.ebank.credit.dto;

import java.math.BigDecimal;

/**
 * Corps d'un depot. Il ne contient volontairement aucun identifiant client :
 * l'identite vient toujours du serveur.
 */
public record SubmitCreditRequest(BigDecimal amount, Integer durationMonths) {
}
