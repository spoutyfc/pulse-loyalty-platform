package com.pulseloyalty.commons.messaging;

import java.util.Locale;

/** RabbitMQ names shared by publishers and consumers. Consumers own the queues behind them. */
public final class TaskRouting {

  public static final String TASK_EXCHANGE = "pulse.tasks";
  public static final String NOTIFICATION_PREFIX = "notification.";
  public static final String FRAUD_REVIEW = "fraud.review";

  private TaskRouting() {}

  public static String notificationKey(NotificationTask.Channel channel) {
    return NOTIFICATION_PREFIX + channel.name().toLowerCase(Locale.ROOT);
  }
}
