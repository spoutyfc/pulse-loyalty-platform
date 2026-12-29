package com.pulseloyalty.core.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulseloyalty.commons.events.PointsPosted;
import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.commons.events.Topics;
import com.pulseloyalty.commons.messaging.FraudReviewTask;
import com.pulseloyalty.commons.messaging.NotificationTask;
import com.pulseloyalty.commons.messaging.NotificationTask.Channel;
import com.pulseloyalty.commons.messaging.NotificationTask.Template;
import com.pulseloyalty.commons.messaging.TaskRouting;
import com.pulseloyalty.core.account.LedgerEntry;
import com.pulseloyalty.core.account.LoyaltyAccount;
import com.pulseloyalty.core.account.Member;
import com.pulseloyalty.core.outbox.OutboxMessage.Transport;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records outgoing messages in the caller's Oracle transaction. {@link OutboxRelay} delivers them.
 *
 * <p>Facts that several consumers may care about go to Kafka; work for exactly one consumer goes to
 * RabbitMQ (ADR 0001).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Outbox {

  private final OutboxRepository messages;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  Outbox(OutboxRepository messages, ObjectMapper objectMapper, Clock clock) {
    this.messages = messages;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  public void purchaseRecorded(PurchaseRecorded event) {
    save(event.eventId(), Transport.KAFKA, Topics.PURCHASES, event.memberId(), event);
  }

  public void pointsPosted(LedgerEntry entry, LoyaltyAccount account) {
    var event =
        new PointsPosted(
            entry.getId(),
            entry.getMemberId(),
            entry.getLedgerVersion(),
            entry.getEntryType().name(),
            entry.getPoints(),
            entry.getBalanceAfter(),
            account.getLifetimePoints(),
            account.getTier().name(),
            entry.getSourceRef(),
            entry.getOccurredAt());
    save(event.eventId(), Transport.KAFKA, Topics.POINTS, event.memberId(), event);
  }

  public void notify(Member member, Template template, Map<String, String> parameters) {
    var allParameters = new HashMap<>(parameters);
    allParameters.put("firstName", member.getFirstName());
    var task =
        new NotificationTask(
            UUID.randomUUID(),
            member.getId(),
            Channel.EMAIL,
            template,
            member.getEmail(),
            allParameters);
    save(
        task.taskId(),
        Transport.RABBITMQ,
        TaskRouting.notificationKey(task.channel()),
        member.getId(),
        task);
  }

  public void requestFraudReview(FraudReviewTask task) {
    save(task.taskId(), Transport.RABBITMQ, TaskRouting.FRAUD_REVIEW, task.memberId(), task);
  }

  private void save(
      UUID eventId, Transport transport, String destination, UUID memberId, Object payload) {
    try {
      messages.save(
          new OutboxMessage(
              eventId,
              transport,
              destination,
              memberId.toString(),
              objectMapper.writeValueAsString(payload),
              TraceContext.currentTraceparent(),
              clock.instant()));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Cannot serialise " + payload.getClass().getSimpleName(), e);
    }
  }
}
