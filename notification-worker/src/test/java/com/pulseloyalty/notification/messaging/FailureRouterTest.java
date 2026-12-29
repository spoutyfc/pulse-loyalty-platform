package com.pulseloyalty.notification.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

@ExtendWith(MockitoExtension.class)
class FailureRouterTest {

  private static final String KEY = "notification.email";

  @Mock private RabbitTemplate rabbit;
  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private FailureRouter router;

  @BeforeEach
  void setUp() {
    var delays = List.of(Duration.ofSeconds(1), Duration.ofSeconds(2));
    router = new FailureRouter(rabbit, new RetryProperties(delays), meters);
  }

  @Test
  void transientFailuresClimbTheRetryLadderThenDeadLetter() {
    brokerAnswers(true);
    var message = message();

    router.route(message, new IllegalStateException("down"));
    router.route(message, new IllegalStateException("down"));
    router.route(message, new IllegalStateException("down"));

    var order = inOrder(rabbit);
    order.verify(rabbit).send(eq("pulse.retry.1"), eq(KEY), eq(message), any());
    order.verify(rabbit).send(eq("pulse.retry.2"), eq(KEY), eq(message), any());
    order.verify(rabbit).send(eq("pulse.dead-letter"), eq(KEY), eq(message), any());
    assertThat(count("retried")).isEqualTo(2);
    assertThat(count("dead_lettered")).isEqualTo(1);
  }

  @Test
  void permanentFailuresSkipTheRetries() {
    brokerAnswers(true);
    var message = message();

    router.route(message, new PermanentFailureException("no such mailbox"));

    verify(rabbit).send(eq("pulse.dead-letter"), eq(KEY), eq(message), any());
    assertThat(message.getMessageProperties().<String>getHeader(FailureRouter.ERROR_HEADER))
        .contains("no such mailbox");
  }

  @Test
  void anUnconfirmedMoveFailsSoThatTheOriginalIsRequeued() {
    brokerAnswers(false);

    assertThatThrownBy(() -> router.route(message(), new IllegalStateException("down")))
        .isInstanceOf(AmqpException.class);
    assertThat(count("retried")).isZero();
  }

  private void brokerAnswers(boolean ack) {
    doAnswer(
            call -> {
              call.<CorrelationData>getArgument(3)
                  .getFuture()
                  .complete(new CorrelationData.Confirm(ack, null));
              return null;
            })
        .when(rabbit)
        .send(any(), any(), any(Message.class), any(CorrelationData.class));
  }

  private double count(String action) {
    return meters
        .counter("notification.failures", "queue", "notifications", "action", action)
        .count();
  }

  private static Message message() {
    var properties = new MessageProperties();
    properties.setReceivedRoutingKey(KEY);
    properties.setConsumerQueue("notifications");
    return new Message("{}".getBytes(), properties);
  }
}
