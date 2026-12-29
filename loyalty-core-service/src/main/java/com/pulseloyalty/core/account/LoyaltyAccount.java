package com.pulseloyalty.core.account;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Current points position of one member. Every change goes through {@link #credit} or {@link
 * #debit}, which return the ledger entry that explains it.
 */
@Entity
@Table(name = "loyalty_account")
public class LoyaltyAccount {

  @Id private UUID memberId;

  @Enumerated(EnumType.STRING)
  private Tier tier;

  private long pointsBalance;
  private long lifetimePoints;
  private long ledgerVersion;
  private Instant updatedAt;

  protected LoyaltyAccount() {}

  public static LoyaltyAccount open(UUID memberId, Instant now) {
    var account = new LoyaltyAccount();
    account.memberId = memberId;
    account.tier = Tier.BRONZE;
    account.updatedAt = now;
    return account;
  }

  public LedgerEntry credit(
      EntryType type, long points, String sourceRef, String description, Instant now) {
    if (type == EntryType.BURN || points < 0) {
      throw new IllegalArgumentException("Credit must be a non-negative EARN or BONUS");
    }
    lifetimePoints = Math.addExact(lifetimePoints, points);
    tier = Tier.forLifetimePoints(lifetimePoints);
    return post(type, points, sourceRef, description, now);
  }

  public LedgerEntry debit(long points, String sourceRef, String description, Instant now) {
    if (points <= 0) {
      throw new IllegalArgumentException("Debit must be positive");
    }
    if (points > pointsBalance) {
      throw new InsufficientPointsException(points, pointsBalance);
    }
    return post(EntryType.BURN, -points, sourceRef, description, now);
  }

  private LedgerEntry post(
      EntryType type, long points, String sourceRef, String description, Instant now) {
    pointsBalance = Math.addExact(pointsBalance, points);
    ledgerVersion++;
    updatedAt = now;
    return new LedgerEntry(
        UUID.randomUUID(),
        memberId,
        ledgerVersion,
        type,
        points,
        pointsBalance,
        sourceRef,
        description,
        now);
  }

  public UUID getMemberId() {
    return memberId;
  }

  public Tier getTier() {
    return tier;
  }

  public long getPointsBalance() {
    return pointsBalance;
  }

  public long getLifetimePoints() {
    return lifetimePoints;
  }

  public long getLedgerVersion() {
    return ledgerVersion;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
