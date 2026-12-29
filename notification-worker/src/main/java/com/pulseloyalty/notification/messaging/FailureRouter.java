package com.pulseloyalty.notification.messaging;

import static net.logstash.logback.argument.StructuredArguments.kv;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Moves a failed message to the next retry queue, or to the dead-letter queue.
 *
 * <p>Returns only after the broker has confirmed the copy. The listener then acknowledges the
 * original. If the move fails, this throws, the original is requeued and nothing is lost.
 */
@Component
public class FailureRouter {

  static final String ATTEMPT_HEADER = "x-pulse-attempt";
  static final String ERROR_HEADER = "x-pulse-error";

  private static final Logger log = LoggerFactory.getLogger(FailureRouter.class);
  private static final int MAX_ERROR_LENGTH = 500;

  private final RabbitTemplate rabbit;
  private final RetryProperties retry;
  private final MeterRegistry meters;

  FailureRouter(RabbitTemplate rabbit, RetryProperties retry, MeterRegistry meters) {
    this.rabbit = rabbit;
    this.retry = retry;
    this.meters = meters;
    // Returned messages are handled through CorrelationData; this only silences a default warning.
    rabbit.setReturnsCallback(returned -> {});
  }

  public void route(Message message, Exception failure) {
    var properties = message.getMessageProperties();
    int previousAttempts =
        properties.getHeader(ATTEMPT_HEADER) instanceof Number attempts ? attempts.intValue() : 0;
    int nextAttempt = previousAttempts + 1;
    boolean deadLetter =
        failure instanceof PermanentFailureException || nextAttempt > retry.delays().size();
    String exchange =
        deadLetter ? QueueTopology.DEAD_LETTER_EXCHANGE : QueueTopology.retryExchange(nextAttempt);

    properties.setHeader(ATTEMPT_HEADER, nextAttempt);
    properties.setHeader(ERROR_HEADER, describe(failure));
    publish(exchange, properties.getReceivedRoutingKey(), message);

    meters
        .counter(
            "notification.failures",
            "queue",
            properties.getConsumerQueue(),
            "action",
            deadLetter ? "dead_lettered" : "retried")
        .increment();
    log.warn(
        deadLetter ? "Task dead-lettered" : "Task scheduled for retry",
        kv("messageId", properties.getMessageId()),
        kv("attempt", nextAttempt),
        kv("error", describe(failure)));
  }

  private void publish(String exchange, String routingKey, Message message) {
    var correlation = new CorrelationData(UUID.randomUUID().toString());
    rabbit.send(exchange, routingKey, message, correlation);
    try {
      var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
      if (!confirm.isAck() || correlation.getReturned() != null) {
        throw new AmqpException("Broker did not accept the message for " + exchange);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AmqpException("Interrupted while routing a failed message", e);
    } catch (ExecutionException | TimeoutException e) {
      throw new AmqpException("No confirmation from the broker for " + exchange, e);
    }
  }

  private static String describe(Exception failure) {
    String text = failure.getClass().getSimpleName() + ": " + failure.getMessage();
    return text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
  }
}
