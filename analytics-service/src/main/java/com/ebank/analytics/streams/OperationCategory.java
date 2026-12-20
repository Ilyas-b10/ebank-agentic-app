package com.ebank.analytics.streams;

/** Depot (credit), retrait (debit) ou jambe d'un virement (un virement = une jambe DEBIT + une jambe CREDIT). */
public enum OperationCategory {
    DEPOSIT,
    WITHDRAWAL,
    TRANSFER
}
