package com.pulseloyalty.notification.fraud;

import static net.logstash.logback.argument.StructuredArguments.kv;

import com.pulseloyalty.commons.messaging.FraudReviewTask;
import com.pulseloyalty.notification.messaging.QueueTopology;
import com.pulseloyalty.notification.messaging.TaskConsumer;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Opens a review case for a suspicious redemption. A case is a structured log event, which the
 * Splunk alert "Pulse - Fraud review opened" routes to the fraud team.
 */
@Component
class FraudReviewListener {

  private static final Logger log = LoggerFactory.getLogger(FraudReviewListener.class);

  private final TaskConsumer consumer;
  private final MeterRegistry meters;

  FraudReviewListener(TaskConsumer consumer, MeterRegistry meters) {
    this.consumer = consumer;
    this.meters = meters;
  }

  @RabbitListener(queues = QueueTopology.FRAUD_REVIEW)
  void onMessage(Message message) {
    consumer.consume(message, FraudReviewTask.class, this::openCase);
  }

  private void openCase(FraudReviewTask task) {
    log.warn(
        "Fraud review opened",
        kv("caseId", task.taskId()),
        kv("memberId", task.memberId()),
        kv("redemptionId", task.redemptionId()),
        kv("points", task.points()),
        kv("reason", task.reason()));
    meters.counter("fraud.reviews.opened").increment();
  }
}
