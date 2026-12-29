package com.pulseloyalty.notification.messaging;

import com.pulseloyalty.commons.messaging.TaskRouting;
import java.util.ArrayList;
import java.util.List;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarable;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares the queues this worker owns.
 *
 * <pre>
 * pulse.tasks (topic) ──notification.*──► notifications ──► listener
 *        ▲            ──fraud.*─────────► fraud-review  ──► listener
 *        │                                                    │ transient failure, attempt n
 *        └── TTL expires ◄── pulse.retry.n (queue) ◄──────────┤
 *                                                             │ permanent failure or no retries left
 *                          notifications.dlq, fraud-review.dlq ◄── pulse.dead-letter (topic)
 * </pre>
 *
 * Messages keep their original routing key all the way round, so an expired retry finds its way
 * back to the queue it came from. All queues are quorum queues and dead-letter at least once.
 */
@Configuration(proxyBeanMethods = false)
public class QueueTopology {

  public static final String NOTIFICATIONS = "notifications";
  public static final String FRAUD_REVIEW = "fraud-review";
  public static final String DEAD_LETTER_EXCHANGE = "pulse.dead-letter";
  static final String DEAD_LETTER_SUFFIX = ".dlq";
  private static final String RETRY_PREFIX = "pulse.retry.";

  static String retryExchange(int attempt) {
    return RETRY_PREFIX + attempt;
  }

  @Bean
  Declarables taskTopology(RetryProperties retry) {
    var tasks = new TopicExchange(TaskRouting.TASK_EXCHANGE);
    var deadLetters = new TopicExchange(DEAD_LETTER_EXCHANGE);
    List<Declarable> all = new ArrayList<>(List.of(tasks, deadLetters));

    addWorkQueue(all, tasks, deadLetters, NOTIFICATIONS, "notification.#");
    addWorkQueue(all, tasks, deadLetters, FRAUD_REVIEW, "fraud.#");
    for (int attempt = 1; attempt <= retry.delays().size(); attempt++) {
      var exchange = new FanoutExchange(retryExchange(attempt));
      Queue queue =
          quorum(retryExchange(attempt))
              .ttl(Math.toIntExact(retry.delays().get(attempt - 1).toMillis()))
              .deadLetterExchange(TaskRouting.TASK_EXCHANGE)
              .build();
      all.addAll(List.of(exchange, queue, BindingBuilder.bind(queue).to(exchange)));
    }
    return new Declarables(all);
  }

  private static void addWorkQueue(
      List<Declarable> all,
      TopicExchange tasks,
      TopicExchange deadLetters,
      String name,
      String routingPattern) {
    // The delivery limit catches messages that kill the consumer before it can route them.
    Queue queue = quorum(name).deliveryLimit(5).deadLetterExchange(DEAD_LETTER_EXCHANGE).build();
    Queue deadLetterQueue = QueueBuilder.durable(name + DEAD_LETTER_SUFFIX).quorum().build();
    Binding work = BindingBuilder.bind(queue).to(tasks).with(routingPattern);
    Binding dead = BindingBuilder.bind(deadLetterQueue).to(deadLetters).with(routingPattern);
    all.addAll(List.of(queue, deadLetterQueue, work, dead));
  }

  /** At-least-once dead-lettering requires the reject-publish overflow policy. */
  private static QueueBuilder quorum(String name) {
    return QueueBuilder.durable(name)
        .quorum()
        .withArgument("x-dead-letter-strategy", "at-least-once")
        .withArgument("x-overflow", "reject-publish");
  }
}
