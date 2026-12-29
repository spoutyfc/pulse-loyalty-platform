package com.pulseloyalty.notification.delivery;

import static net.logstash.logback.argument.StructuredArguments.kv;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.pulseloyalty.commons.messaging.NotificationTask.Channel;
import com.pulseloyalty.notification.messaging.PermanentFailureException;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stands in for an email, SMS or push provider: it logs instead of sending.
 *
 * <p>Two reserved domains make failure handling visible in a demo: {@code @bounce.example} is
 * rejected for good and {@code @outage.example} always fails with a retryable error.
 *
 * <p>Like real providers it honours idempotency keys. This one remembers them per instance only.
 */
@Component
class SimulatedGateway implements NotificationGateway {

  private static final Logger log = LoggerFactory.getLogger(SimulatedGateway.class);

  private final Cache<UUID, Boolean> delivered =
      Caffeine.newBuilder().maximumSize(100_000).expireAfterWrite(Duration.ofHours(24)).build();

  @Override
  public void send(
      UUID idempotencyKey, Channel channel, String recipient, RenderedMessage message) {
    if (recipient.endsWith("@bounce.example")) {
      throw new PermanentFailureException("Provider rejected the recipient");
    }
    if (recipient.endsWith("@outage.example")) {
      throw new IllegalStateException("Provider unavailable");
    }
    if (delivered.asMap().putIfAbsent(idempotencyKey, true) != null) {
      log.info("Duplicate notification suppressed", kv("taskId", idempotencyKey));
      return;
    }
    log.info(
        "Notification delivered",
        kv("taskId", idempotencyKey),
        kv("channel", channel),
        kv("recipient", mask(recipient)),
        kv("subject", message.subject()));
  }

  /** Keeps personal data out of the logs: ada@example.com becomes a***@example.com. */
  static String mask(String recipient) {
    int at = recipient.indexOf('@');
    return at > 0 ? recipient.charAt(0) + "***" + recipient.substring(at) : "***";
  }
}
