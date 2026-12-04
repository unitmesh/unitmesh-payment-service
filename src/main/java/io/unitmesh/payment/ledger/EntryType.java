package io.unitmesh.payment.ledger;

public enum EntryType {
    DEBIT,
    CREDIT;

    public EntryType inverse() {
        return this == DEBIT ? CREDIT : DEBIT;
    }
}
