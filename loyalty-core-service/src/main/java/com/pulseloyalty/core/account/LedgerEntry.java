package com.pulseloyalty.core.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** One immutable line of a member's points history. */
@Entity
@Immutable
@Table(name = "ledger_entry")
public class LedgerEntry {

  @Id
  @Column(name = "entry_id")
  private UUID id;

  private UUID memberId;
  private long ledgerVersion;

  @Enumerated(EnumType.STRING)
  private EntryType entryType;

  private long points;
  private long balanceAfter;
  private String sourceRef;
  private String description;
  private Instant occurredAt;

  protected LedgerEntry() {}

  LedgerEntry(
      UUID id,
      UUID memberId,
      long ledgerVersion,
      EntryType entryType,
      long points,
      long balanceAfter,
      String sourceRef,
      String description,
      Instant occurredAt) {
    this.id = id;
    this.memberId = memberId;
    this.ledgerVersion = ledgerVersion;
    this.entryType = entryType;
    this.points = points;
    this.balanceAfter = balanceAfter;
    this.sourceRef = sourceRef;
    this.description = description;
    this.occurredAt = occurredAt;
  }

  public UUID getId() {
    return id;
  }

  public UUID getMemberId() {
    return memberId;
  }

  public long getLedgerVersion() {
    return ledgerVersion;
  }

  public EntryType getEntryType() {
    return entryType;
  }

  public long getPoints() {
    return points;
  }

  public long getBalanceAfter() {
    return balanceAfter;
  }

  public String getSourceRef() {
    return sourceRef;
  }

  public String getDescription() {
    return description;
  }

  public Instant getOccurredAt() {
    return occurredAt;
  }
}
