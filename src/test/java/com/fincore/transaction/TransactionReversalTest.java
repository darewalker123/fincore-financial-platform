package com.fincore.transaction;

import com.fincore.ledger.LedgerEntry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TransactionReversalTest {
    @Test
    void reversesDepositBackToTheSettlementAccount() {
        var entries = TransactionService.reversalEntries(UUID.randomUUID(), "DEPOSIT", null,
                "FC-SAVINGS", new BigDecimal("20.00"));

        assertEntry(entries.get(0), "FC-SAVINGS", "DEBIT");
        assertEntry(entries.get(1), "SYS:SETTLEMENT", "CREDIT");
        assertBalanced(entries.get(0), entries.get(1));
    }

    @Test
    void reversesWithdrawalFromTheSettlementAccount() {
        var entries = TransactionService.reversalEntries(UUID.randomUUID(), "WITHDRAWAL", "FC-CURRENT",
                null, new BigDecimal("20.00"));

        assertEntry(entries.get(0), "SYS:SETTLEMENT", "DEBIT");
        assertEntry(entries.get(1), "FC-CURRENT", "CREDIT");
        assertBalanced(entries.get(0), entries.get(1));
    }

    @Test
    void reversesTransferToTheOriginalSource() {
        var entries = TransactionService.reversalEntries(UUID.randomUUID(), "TRANSFER", "FC-SOURCE",
                "FC-DESTINATION", new BigDecimal("20.00"));

        assertEntry(entries.get(0), "FC-DESTINATION", "DEBIT");
        assertEntry(entries.get(1), "FC-SOURCE", "CREDIT");
        assertBalanced(entries.get(0), entries.get(1));
    }

    private static void assertEntry(LedgerEntry entry, String account, String side) {
        assertEquals(account, entry.getAccountRef());
        assertEquals(side, entry.getEntryType());
    }

    private static void assertBalanced(LedgerEntry debit, LedgerEntry credit) {
        assertEquals(0, debit.getAmount().compareTo(credit.getAmount()));
    }
}
