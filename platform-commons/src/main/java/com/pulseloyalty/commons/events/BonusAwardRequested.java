package com.pulseloyalty.commons.events;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.Instant;
import java.util.UUID;

/**
 * Published to {@link Topics#BONUS_AWARDS} when a promotion matches a purchase. A promotion pays
 * out at most once per order: {@link #sourceRef()} is the deduplication key.
 */
public record BonusAwardRequested(
    UUID eventId,
    UUID memberId,
    String orderId,
    String promotionCode,
    String promotionName,
    long bonusPoints,
    Instant occurredAt) {

  @JsonIgnore
  public String sourceRef() {
    return promotionCode + ":" + orderId;
  }
}
