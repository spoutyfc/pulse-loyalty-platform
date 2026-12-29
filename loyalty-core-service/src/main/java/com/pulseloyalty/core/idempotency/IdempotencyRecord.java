package com.pulseloyalty.core.idempotency;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

  @Embeddable
  public record Key(UUID memberId, String idempotencyKey) implements Serializable {}

  @EmbeddedId private Key id;
  private String requestHash;
  @Lob private String responseBody;
  private Instant createdAt;

  protected IdempotencyRecord() {}

  IdempotencyRecord(Key id, String requestHash, String responseBody, Instant createdAt) {
    this.id = id;
    this.requestHash = requestHash;
    this.responseBody = responseBody;
    this.createdAt = createdAt;
  }

  String getRequestHash() {
    return requestHash;
  }

  String getResponseBody() {
    return responseBody;
  }
}
