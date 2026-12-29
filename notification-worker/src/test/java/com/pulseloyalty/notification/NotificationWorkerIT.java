package com.pulseloyalty.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulseloyalty.commons.messaging.FraudReviewTask;
import com.pulseloyalty.commons.messaging.NotificationTask;
import com.pulseloyalty.commons.messaging.NotificationTask.Channel;
import com.pulseloyalty.commons.messaging.NotificationTask.Template;
import com.pulseloyalty.commons.messaging.TaskRouting;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.RabbitMQContainer;

/** Exercises delivery, retry and dead-lettering against a real RabbitMQ container. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "spring.profiles.active=plain",
      "pulse.retry.delays=100ms,200ms"
    })
@Import(NotificationWorkerIT.Containers.class)
@DirtiesContext
class NotificationWorkerIT {

  @TestConfiguration(proxyBeanMethods = false)
  static class Containers {

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbit() {
      return new RabbitMQContainer("rabbitmq:4.1-management");
    }
  }

  @Autowired private RabbitTemplate rabbit;
  @Autowired private MeterRegistry meters;
  @Autowired private ObjectMapper json;

  @Test
  void deliversANotification() throws Exception {
    double before = delivered();

    publish("notification.email", notification("ada@example.com"));

    await().untilAsserted(() -> assertThat(delivered()).isEqualTo(before + 1));
  }

  @Test
  void retryableFailureEndsInTheDeadLetterQueueAfterEveryRetry() throws Exception {
    var task = notification("ada@outage.example");

    publish("notification.email", task);

    Message dead = deadLetterContaining("notifications.dlq", task.taskId().toString());
    assertThat(dead.getMessageProperties().<Integer>getHeader("x-pulse-attempt")).isEqualTo(3);
    assertThat(dead.getMessageProperties().<String>getHeader("x-pulse-error"))
        .contains("Provider unavailable");
    assertThat(dead.getMessageProperties().getReceivedRoutingKey()).isEqualTo("notification.email");
  }

  @Test
  void unreadableTaskIsDeadLetteredWithoutRetries() {
    String body = "{broken " + UUID.randomUUID();
    rabbit.send(
        TaskRouting.TASK_EXCHANGE,
        TaskRouting.FRAUD_REVIEW,
        new Message(body.getBytes(StandardCharsets.UTF_8), new MessageProperties()));

    Message dead = deadLetterContaining("fraud-review.dlq", body);

    assertThat(dead.getMessageProperties().<Integer>getHeader("x-pulse-attempt")).isEqualTo(1);
  }

  @Test
  void opensAFraudReview() throws Exception {
    double before = meters.counter("fraud.reviews.opened").count();

    publish(
        TaskRouting.FRAUD_REVIEW,
        new FraudReviewTask(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            20_000,
            "test",
            Instant.now()));

    await()
        .untilAsserted(
            () -> assertThat(meters.counter("fraud.reviews.opened").count()).isEqualTo(before + 1));
  }

  private double delivered() {
    return meters
        .counter("notification.delivered", "channel", "email", "template", "welcome")
        .count();
  }

  private void publish(String routingKey, Object task) throws JsonProcessingException {
    rabbit.send(
        TaskRouting.TASK_EXCHANGE,
        routingKey,
        new Message(json.writeValueAsBytes(task), new MessageProperties()));
  }

  private Message deadLetterContaining(String queue, String text) {
    return await()
        .atMost(Duration.ofSeconds(15))
        .until(
            () -> rabbit.receive(queue, 200),
            message ->
                message != null
                    && new String(message.getBody(), StandardCharsets.UTF_8).contains(text));
  }

  private static NotificationTask notification(String recipient) {
    return new NotificationTask(
        UUID.randomUUID(),
        UUID.randomUUID(),
        Channel.EMAIL,
        Template.WELCOME,
        recipient,
        Map.of("firstName", "Ada"));
  }
}
