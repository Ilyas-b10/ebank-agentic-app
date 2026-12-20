package com.ebank.analytics.streams;

/**
 * Agregat d'une fenetre de temps (pour un compte, ou somme de plusieurs comptes / fenetres).
 * debit + credit couvrent toutes les operations ; deposits, withdrawals, transfersOut et transfersIn en donnent
 * le detail. Un virement compte une jambe sortante sur le compte debite et une jambe entrante sur le compte credite.
 *
 * @param count nombre total d'operations (= debit.count + credit.count)
 */
public record OperationStats(long count, Amount debit, Amount credit, Amount deposits, Amount withdrawals,
                             Amount transfersOut, Amount transfersIn) {

    public static final OperationStats EMPTY =
            new OperationStats(0, Amount.ZERO, Amount.ZERO, Amount.ZERO, Amount.ZERO, Amount.ZERO, Amount.ZERO);

    public OperationStats plus(OperationEvent e) {
        boolean isDebit = e.type() == OperationType.DEBIT;
        double a = e.amount();
        return new OperationStats(count + 1,
                isDebit ? debit.plus(a) : debit,
                isDebit ? credit : credit.plus(a),
                e.category() == OperationCategory.DEPOSIT ? deposits.plus(a) : deposits,
                e.category() == OperationCategory.WITHDRAWAL ? withdrawals.plus(a) : withdrawals,
                e.category() == OperationCategory.TRANSFER && isDebit ? transfersOut.plus(a) : transfersOut,
                e.category() == OperationCategory.TRANSFER && !isDebit ? transfersIn.plus(a) : transfersIn);
    }

    public OperationStats plus(OperationStats o) {
        return new OperationStats(count + o.count, debit.plus(o.debit), credit.plus(o.credit),
                deposits.plus(o.deposits), withdrawals.plus(o.withdrawals),
                transfersOut.plus(o.transfersOut), transfersIn.plus(o.transfersIn));
    }
}
