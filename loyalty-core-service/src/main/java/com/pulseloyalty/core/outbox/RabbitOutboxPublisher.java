package com.pulseloyalty.core.outbox;

import com.pulseloyalty.commons.messaging.TaskRouting;
import com.pulseloyalty.core.outbox.OutboxMessage.Transport;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

/**
 * Publishes persistent messages with publisher confirms. Messages are mandatory: if no queue is
 * bound yet, the broker returns the message and it stays in the outbox instead of vanishing.
 */
@Component
class RabbitOutboxPublisher implements OutboxPublisher {

  private final RabbitTemplate rabbit;

  RabbitOutboxPublisher(RabbitTemplate rabbit) {
    this.rabbit = rabbit;
    // Returned messages are handled through CorrelationData; this only silences a default warning.
    rabbit.setReturnsCallback(returned -> {});
  }

  @Override
  public Transport transport() {
    return Transport.RABBITMQ;
  }

  @Override
  public CompletableFuture<Void> publish(OutboxMessage message) {
    var amqpMessage =
        MessageBuilder.withBody(message.getPayload().getBytes(StandardCharsets.UTF_8))
            .setContentType(MessageProperties.CONTENT_TYPE_JSON)
            .setMessageId(message.getEventId().toString())
            .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
            .build();
    var correlation = new CorrelationData(message.getEventId().toString());
    rabbit.send(TaskRouting.TASK_EXCHANGE, message.getDestination(), amqpMessage, correlation);
    return correlation
        .getFuture()
        .thenAccept(
            confirm -> {
              if (!confirm.isAck()) {
                throw new AmqpException("Broker rejected message: " + confirm.getReason());
              }
              if (correlation.getReturned() != null) {
                throw new AmqpException("No queue bound for " + message.getDestination());
              }
            });
  }

  @Configuration(proxyBeanMethods = false)
  static class Topology {

    @Bean
    TopicExchange taskExchange() {
      return new TopicExchange(TaskRouting.TASK_EXCHANGE);
    }
  }
}
