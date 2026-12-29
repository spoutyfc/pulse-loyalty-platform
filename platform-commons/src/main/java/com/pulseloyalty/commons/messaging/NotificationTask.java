package com.pulseloyalty.commons.messaging;

import java.util.Map;
import java.util.UUID;

/** A unit of work on the RabbitMQ notification queue. {@code taskId} is the idempotency key. */
public record NotificationTask(
    UUID taskId,
    UUID memberId,
    Channel channel,
    Template template,
    String recipient,
    Map<String, String> parameters) {

  public enum Channel {
    EMAIL,
    SMS,
    PUSH
  }

  public enum Template {
    WELCOME,
    TIER_UPGRADED,
    BONUS_AWARDED,
    REDEMPTION_CONFIRMED
  }
}
