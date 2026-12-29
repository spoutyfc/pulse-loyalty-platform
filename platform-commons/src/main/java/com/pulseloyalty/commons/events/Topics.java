package com.pulseloyalty.commons.events;

/** Kafka topic names. The version suffix changes only for breaking schema changes. */
public final class Topics {

  public static final String PURCHASES = "loyalty.purchases.v1";
  public static final String POINTS = "loyalty.points.v1";
  public static final String BONUS_AWARDS = "loyalty.bonus-awards.v1";
  public static final String DEAD_LETTER_SUFFIX = ".dlt";

  private Topics() {}
}
