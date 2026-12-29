package com.pulseloyalty.core.account;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TierTest {

  @ParameterizedTest
  @CsvSource({
    "0, BRONZE",
    "999, BRONZE",
    "1000, SILVER",
    "4999, SILVER",
    "5000, GOLD",
    "14999, GOLD",
    "15000, PLATINUM",
    "9000000, PLATINUM"
  })
  void isDeterminedByLifetimePoints(long lifetimePoints, Tier expected) {
    assertThat(Tier.forLifetimePoints(lifetimePoints)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource({
    "BRONZE, 10000, 100",
    "BRONZE, 99, 0",
    "BRONZE, 10099, 100",
    "SILVER, 10000, 125",
    "SILVER, 199, 2",
    "GOLD, 10000, 150",
    "PLATINUM, 4999, 99"
  })
  void convertsSpendToPointsRoundingDown(Tier tier, long cents, long expectedPoints) {
    assertThat(tier.pointsForSpend(cents)).isEqualTo(expectedPoints);
  }
}
