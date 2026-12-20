package com.ebank.analytics.streams;

import java.time.Instant;

/** Notification temps reel (SSE) envoyee au tableau de bord apres la prise en compte d'une operation. */
public record LiveOperation(String eventId, String accountId, OperationType type, OperationCategory category,
                            double amount, Instant operationDate) {

    static LiveOperation of(OperationEvent e) {
        return new LiveOperation(e.eventId(), e.accountId(), e.type(), e.category(), e.amount(), e.operationDate());
    }
}
