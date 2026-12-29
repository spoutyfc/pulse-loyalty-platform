package com.pulseloyalty.core.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A message that must reach a broker because the transaction that wrote it committed. */
@Entity
@Table(name = "outbox_message")
public class OutboxMessage {

  public enum Transport {
    KAFKA,
    RABBITMQ
  }

  /** Allocation size 1: pooled ids would let two instances publish one member's events reversed. */
  @Id
  @Column(name = "outbox_id")
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "outbox_seq")
  @SequenceGenerator(name = "outbox_seq", sequenceName = "outbox_seq", allocationSize = 1)
  private Long id;

  private UUID eventId;

  @Enumerated(EnumType.STRING)
  private Transport transport;

  /** Kafka topic, or RabbitMQ routing key. */
  private String destination;

  private String messageKey;
  @Lob private String payload;
  private String traceparent;
  private Instant createdAt;
  private Instant publishedAt;

  protected OutboxMessage() {}

  OutboxMessage(
      UUID eventId,
      Transport transport,
      String destination,
      String messageKey,
      String payload,
      String traceparent,
      Instant createdAt) {
    this.eventId = eventId;
    this.transport = transport;
    this.destination = destination;
    this.messageKey = messageKey;
    this.payload = payload;
    this.traceparent = traceparent;
    this.createdAt = createdAt;
  }

  void markPublished(Instant now) {
    publishedAt = now;
  }

  public Long getId() {
    return id;
  }

  public UUID getEventId() {
    return eventId;
  }

  public Transport getTransport() {
    return transport;
  }

  public String getDestination() {
    return destination;
  }

  public String getMessageKey() {
    return messageKey;
  }

  public String getPayload() {
    return payload;
  }

  public String getTraceparent() {
    return traceparent;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getPublishedAt() {
    return publishedAt;
  }
}
