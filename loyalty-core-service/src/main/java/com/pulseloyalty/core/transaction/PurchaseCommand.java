package com.pulseloyalty.core.transaction;

import com.pulseloyalty.commons.events.PurchaseRecorded.LineItem;
import java.util.List;

public record PurchaseCommand(
    String orderId, Channel channel, String currency, List<LineItem> items) {

  public enum Channel {
    STORE,
    WEB,
    MOBILE
  }

  public long totalCents() {
    return items.stream().mapToLong(LineItem::totalCents).reduce(0, Math::addExact);
  }
}
