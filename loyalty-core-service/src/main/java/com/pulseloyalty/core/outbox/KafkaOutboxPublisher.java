package com.pulseloyalty.core.outbox;

import com.pulseloyalty.core.outbox.OutboxMessage.Transport;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/** Keys every record by member id, so one member's events stay ordered within a partition. */
@Component
class KafkaOutboxPublisher implements OutboxPublisher {

  private final KafkaTemplate<String, String> kafka;

  KafkaOutboxPublisher(KafkaTemplate<String, String> kafka) {
    this.kafka = kafka;
  }

  @Override
  public Transport transport() {
    return Transport.KAFKA;
  }

  @Override
  public CompletableFuture<Void> publish(OutboxMessage message) {
    var record =
        new ProducerRecord<>(
            message.getDestination(), message.getMessageKey(), message.getPayload());
    record
        .headers()
        .add("eventId", message.getEventId().toString().getBytes(StandardCharsets.UTF_8));
    return kafka.send(record).thenApply(result -> null);
  }
}
