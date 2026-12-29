package com.pulseloyalty.core.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LoyaltyAccountTest {

  private static final Instant NOW = Instant.parse("2026-01-15T10:00:00Z");

  private final LoyaltyAccount account = LoyaltyAccount.open(UUID.randomUUID(), NOW);

  @Test
  void creditRaisesBalanceAndLifetimePointsAndMayUpgradeTheTier() {
    var entry = account.credit(EntryType.EARN, 1_200, "order-1", "Purchase", NOW);

    assertThat(entry.getPoints()).isEqualTo(1_200);
    assertThat(entry.getBalanceAfter()).isEqualTo(1_200);
    assertThat(entry.getLedgerVersion()).isEqualTo(1);
    assertThat(account.getLifetimePoints()).isEqualTo(1_200);
    assertThat(account.getTier()).isEqualTo(Tier.SILVER);
  }

  @Test
  void debitLowersTheBalanceButKeepsLifetimePointsAndTier() {
    account.credit(EntryType.EARN, 1_200, "order-1", "Purchase", NOW);

    var entry = account.debit(1_000, "redemption-1", "Reward", NOW);

    assertThat(entry.getPoints()).isEqualTo(-1_000);
    assertThat(entry.getLedgerVersion()).isEqualTo(2);
    assertThat(account.getPointsBalance()).isEqualTo(200);
    assertThat(account.getLifetimePoints()).isEqualTo(1_200);
    assertThat(account.getTier()).isEqualTo(Tier.SILVER);
  }

  @Test
  void debitBeyondTheBalanceIsRejectedAndChangesNothing() {
    account.credit(EntryType.EARN, 50, "order-1", "Purchase", NOW);

    assertThatThrownBy(() -> account.debit(51, "redemption-1", "Reward", NOW))
        .isInstanceOf(InsufficientPointsException.class);

    assertThat(account.getPointsBalance()).isEqualTo(50);
    assertThat(account.getLedgerVersion()).isEqualTo(1);
  }

  @Test
  void rejectsMovementsWithTheWrongSign() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> account.credit(EntryType.EARN, -1, "x", "x", NOW));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> account.credit(EntryType.BURN, 1, "x", "x", NOW));
    assertThatIllegalArgumentException().isThrownBy(() -> account.debit(0, "x", "x", NOW));
  }
}
