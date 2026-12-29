package com.pulseloyalty.notification.delivery;

import com.pulseloyalty.commons.messaging.NotificationTask.Channel;
import java.util.UUID;

/** Hands a rendered notification to a delivery provider. */
public interface NotificationGateway {

  /**
   * @param idempotencyKey repeated calls with the same key must deliver at most once
   * @throws com.pulseloyalty.notification.messaging.PermanentFailureException if the provider will
   *     never accept this notification
   * @throws RuntimeException for failures worth retrying
   */
  void send(UUID idempotencyKey, Channel channel, String recipient, RenderedMessage message);

  record RenderedMessage(String subject, String body) {}
}
