package com.pulseloyalty.core.retention;

import com.pulseloyalty.core.idempotency.IdempotencyRepository;
import com.pulseloyalty.core.outbox.OutboxRepository;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Deletes published outbox rows and expired idempotency keys. Safe to run on every instance. */
@Component
public class RetentionJob {

  @ConfigurationProperties("pulse.retention")
  public record RetentionProperties(Duration publishedOutbox, Duration idempotencyKeys) {}

  private static final Logger log = LoggerFactory.getLogger(RetentionJob.class);

  private final OutboxRepository outbox;
  private final IdempotencyRepository idempotency;
  private final RetentionProperties properties;
  private final Clock clock;

  RetentionJob(
      OutboxRepository outbox,
      IdempotencyRepository idempotency,
      RetentionProperties properties,
      Clock clock) {
    this.outbox = outbox;
    this.idempotency = idempotency;
    this.properties = properties;
    this.clock = clock;
  }

  @Scheduled(cron = "${pulse.retention.cron:0 15 3 * * *}")
  @Transactional
  public void purge() {
    var now = clock.instant();
    int outboxRows = outbox.deletePublishedBefore(now.minus(properties.publishedOutbox()));
    int keys = idempotency.deleteCreatedBefore(now.minus(properties.idempotencyKeys()));
    log.info("Retention purge removed {} outbox rows and {} idempotency keys", outboxRows, keys);
  }
}
