package com.pulseloyalty.core.account;

import java.math.BigDecimal;

/** Member tiers, ordered from lowest to highest. Tiers depend on lifetime points only. */
public enum Tier {
  BRONZE(0, "1.00"),
  SILVER(1_000, "1.25"),
  GOLD(5_000, "1.50"),
  PLATINUM(15_000, "2.00");

  private final long lifetimePointsRequired;
  private final BigDecimal earnMultiplier;

  Tier(long lifetimePointsRequired, String earnMultiplier) {
    this.lifetimePointsRequired = lifetimePointsRequired;
    this.earnMultiplier = new BigDecimal(earnMultiplier);
  }

  public static Tier forLifetimePoints(long lifetimePoints) {
    Tier result = BRONZE;
    for (Tier tier : values()) {
      if (lifetimePoints >= tier.lifetimePointsRequired) {
        result = tier;
      }
    }
    return result;
  }

  /** One point per whole currency unit, scaled by the tier multiplier and rounded down. */
  public long pointsForSpend(long amountCents) {
    return BigDecimal.valueOf(amountCents, 2).multiply(earnMultiplier).longValue();
  }
}
