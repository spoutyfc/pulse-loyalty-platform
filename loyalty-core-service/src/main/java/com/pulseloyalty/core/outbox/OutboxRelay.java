package com.pulseloyalty.core.outbox;

import com.pulseloyalty.core.outbox.OutboxMessage.Transport;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.ReceiverContext;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves committed outbox messages to the brokers, at least once and in order.
 *
 * <p>Each transport has its own schedule and lease, so a RabbitMQ outage does not delay Kafka. Only
 * the longest run of accepted messages at the head of the batch is marked published; everything
 * after the first failure is sent again, which preserves order at the price of duplicates.
 * Consumers deduplicate.
 */
@Component
public class OutboxRelay {

  private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

  private final OutboxRepository messages;
  private final Map<Transport, OutboxPublisher> publishers;
  private final OutboxProperties properties;
  private final TransactionTemplate transaction;
  private final ObservationRegistry observations;
  private final Clock clock;

  OutboxRelay(
      OutboxRepository messages,
      List<OutboxPublisher> publishers,
      OutboxProperties properties,
      PlatformTransactionManager transactionManager,
      ObservationRegistry observations,
      MeterRegistry meters,
      Clock clock) {
    this.messages = messages;
    this.publishers =
        publishers.stream()
            .collect(Collectors.toMap(OutboxPublisher::transport, Function.identity()));
    this.properties = properties;
    this.transaction = new TransactionTemplate(transactionManager);
    this.observations = observations;
    this.clock = clock;
    for (Transport transport : Transport.values()) {
      Gauge.builder("loyalty.outbox.pending", () -> messages.countPending(transport.name()))
          .description("Committed messages that no broker has accepted yet")
          .tag("transport", transport.name().toLowerCase())
          .register(meters);
    }
  }

  @Scheduled(fixedDelayString = "${pulse.outbox.poll-interval}")
  void relayKafka() {
    drain(Transport.KAFKA);
  }

  @Scheduled(fixedDelayString = "${pulse.outbox.poll-interval}")
  void relayRabbit() {
    drain(Transport.RABBITMQ);
  }

  private void drain(Transport transport) {
    try {
      Integer published;
      do {
        published = transaction.execute(status -> relayBatch(transport));
      } while (published != null && published == properties.batchSize());
    } catch (RuntimeException e) {
      log.error("Outbox relay for {} failed; retrying on the next poll", transport, e);
    }
  }

  private int relayBatch(Transport transport) {
    if (messages.tryAcquireLease(transport.name()).isEmpty()) {
      return 0;
    }
    List<OutboxMessage> batch = messages.findPending(transport.name(), properties.batchSize());
    List<CompletableFuture<Void>> sends = new ArrayList<>(batch.size());
    for (OutboxMessage message : batch) {
      sends.add(send(message));
    }
    long deadline = System.nanoTime() + properties.sendTimeout().toNanos();
    int accepted = 0;
    while (accepted < batch.size()
        && isAccepted(batch.get(accepted), sends.get(accepted), deadline)) {
      batch.get(accepted).markPublished(clock.instant());
      accepted++;
    }
    return accepted;
  }

  /** Continues the trace of the request that wrote the message, not that of the polling thread. */
  private CompletableFuture<Void> send(OutboxMessage message) {
    var context = new ReceiverContext<OutboxMessage>(TraceContext::readHeader);
    context.setCarrier(message);
    var observation =
        Observation.start("loyalty.outbox.relay", () -> context, observations)
            .lowCardinalityKeyValue("transport", message.getTransport().name().toLowerCase());
    try (var ignored = observation.openScope()) {
      return publishers.get(message.getTransport()).publish(message);
    } catch (RuntimeException e) {
      observation.error(e);
      return CompletableFuture.failedFuture(e);
    } finally {
      observation.stop();
    }
  }

  private boolean isAccepted(OutboxMessage message, CompletableFuture<Void> send, long deadline) {
    try {
      send.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
      return true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    } catch (ExecutionException | TimeoutException e) {
      Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
      log.warn(
          "Outbox message {} to {} not accepted, will retry: {}",
          message.getId(),
          message.getDestination(),
          cause.toString());
      return false;
    }
  }
}
