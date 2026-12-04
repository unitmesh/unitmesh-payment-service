package io.unitmesh.payment.ledger;

import java.math.BigDecimal;

/**
 * Single debit or credit line in a double-entry posting command.
 * Exactly one of accountId (user/application account) or systemAccountType is set.
 */
public record PostingLine(
        String accountId,
        SystemAccountType systemAccountType,
        String currencyId,
        EntryType entryType,
        BigDecimal amount
) {
    public static PostingLine userDebit(String accountId, String currencyId, BigDecimal amount) {
        return new PostingLine(accountId, null, currencyId, EntryType.DEBIT, amount);
    }

    public static PostingLine userCredit(String accountId, String currencyId, BigDecimal amount) {
        return new PostingLine(accountId, null, currencyId, EntryType.CREDIT, amount);
    }

    public static PostingLine systemDebit(SystemAccountType type, String currencyId, BigDecimal amount) {
        return new PostingLine(null, type, currencyId, EntryType.DEBIT, amount);
    }

    public static PostingLine systemCredit(SystemAccountType type, String currencyId, BigDecimal amount) {
        return new PostingLine(null, type, currencyId, EntryType.CREDIT, amount);
    }

    public boolean isUserAccount() {
        return accountId != null;
    }
}
