package io.unitmesh.payment.ledger;

import org.springframework.stereotype.Component;

/**
 * Extension hook invoked inside the ledger posting transaction after writing entries
 * and updating projections, immediately before commit.
 * Default implementation is a no-op; tests may spy or override to verify atomic rollback on mid-posting failure.
 */
@Component
public class PostingPreCommitHook {
    public void beforeCommit(LedgerTransaction transaction) {
        // no-op in production
    }
}
