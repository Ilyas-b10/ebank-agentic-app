package com.ebank.account.events;

import com.ebank.account.enums.OperationCategory;
import com.ebank.account.enums.OperationType;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;

/**
 * Evenement publie dans Kafka (topic ebank.operations, cle = accountId) apres chaque operation enregistree.
 * Contrat consomme par analytics-service. Un virement produit deux evenements (jambe DEBIT et jambe CREDIT)
 * de categorie TRANSFER, relies par le meme transferId.
 *
 * @param eventId       identifiant unique de l'evenement
 * @param operationId   identifiant de l'AccountOperation enregistree
 * @param type          DEBIT ou CREDIT
 * @param category      DEPOSIT, WITHDRAWAL ou TRANSFER
 * @param transferId    identifiant commun aux deux jambes d'un virement, null sinon
 * @param operationDate date de l'operation (ISO-8601, UTC)
 */
public record OperationEvent(String eventId, Long operationId, String accountId, Long customerId,
                             OperationType type, OperationCategory category, double amount, String currency,
                             String transferId,
                             @JsonFormat(shape = JsonFormat.Shape.STRING) Instant operationDate) {
}
