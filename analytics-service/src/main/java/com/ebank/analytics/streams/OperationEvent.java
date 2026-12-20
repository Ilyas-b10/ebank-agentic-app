package com.ebank.analytics.streams;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/** OperationEvent publie par ebank-service (topic ebank.operations, cle = accountId). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OperationEvent(String eventId, Long operationId, String accountId, Long customerId,
                             OperationType type, OperationCategory category, double amount, String currency,
                             String transferId, Instant operationDate) {

    /** Evenement exploitable : sinon il est ignore (et journalise) au lieu de fausser les agregats. */
    public boolean isValid(String key) {
        return accountId != null && !accountId.isBlank() && accountId.equals(key)
                && type != null && category != null && operationDate != null
                && Double.isFinite(amount) && amount > 0;
    }
}
