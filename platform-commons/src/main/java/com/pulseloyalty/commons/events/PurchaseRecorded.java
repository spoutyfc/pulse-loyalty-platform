package com.pulseloyalty.commons.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Published to {@link Topics#PURCHASES} once a purchase has been committed to the ledger. */
public record PurchaseRecorded(
    UUID eventId,
    UUID memberId,
    String orderId,
    String tier,
    String channel,
    String currency,
    long totalCents,
    long basePoints,
    List<LineItem> items,
    Instant occurredAt) {

  public record LineItem(String sku, int quantity, long unitPriceCents) {

    public long totalCents() {
      return Math.multiplyExact(unitPriceCents, (long) quantity);
    }
  }
}
