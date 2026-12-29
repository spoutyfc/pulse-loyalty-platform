package com.pulseloyalty.core.transaction;

import com.pulseloyalty.core.account.EntryType;
import com.pulseloyalty.core.account.LedgerEntry;
import com.pulseloyalty.core.account.LoyaltyAccount;
import com.pulseloyalty.core.account.Tier;
import java.time.Instant;
import java.util.UUID;

public record TransactionReceipt(
    UUID transactionId,
    UUID memberId,
    EntryType type,
    long points,
    long balanceAfter,
    long ledgerVersion,
    Tier tier,
    Instant occurredAt) {

  static TransactionReceipt of(LedgerEntry entry, LoyaltyAccount account) {
    return new TransactionReceipt(
        entry.getId(),
        entry.getMemberId(),
        entry.getEntryType(),
        entry.getPoints(),
        entry.getBalanceAfter(),
        entry.getLedgerVersion(),
        account.getTier(),
        entry.getOccurredAt());
  }
}
