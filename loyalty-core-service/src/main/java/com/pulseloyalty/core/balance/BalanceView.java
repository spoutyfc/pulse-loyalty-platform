package com.pulseloyalty.core.balance;

import com.pulseloyalty.core.account.Tier;
import java.time.Instant;
import java.util.UUID;

/** A member's balance and the store that answered. {@code ledgerVersion} tells how fresh it is. */
public record BalanceView(
    UUID memberId,
    Tier tier,
    long pointsBalance,
    long lifetimePoints,
    long ledgerVersion,
    Instant asOf,
    Source source) {

  public enum Source {
    SPANNER,
    ORACLE
  }
}
