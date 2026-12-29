package com.pulseloyalty.core.balance;

import com.google.cloud.Timestamp;
import com.google.cloud.spanner.DatabaseClient;
import com.google.cloud.spanner.Key;
import com.google.cloud.spanner.Mutation;
import com.google.cloud.spanner.Struct;
import com.google.cloud.spanner.Value;
import com.pulseloyalty.commons.events.PointsPosted;
import com.pulseloyalty.core.account.Tier;
import com.pulseloyalty.core.balance.BalanceView.Source;
import io.grpc.Context;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Repository;

/** Balance projection in Cloud Spanner, readable with strong consistency from any region. */
@Repository
public class SpannerBalanceStore {

  private static final String TABLE = "MemberBalance";
  private static final List<String> COLUMNS =
      List.of("Tier", "PointsBalance", "LifetimePoints", "LedgerVersion", "ProjectedAt");

  private final DatabaseClient database;
  private final SpannerProperties properties;
  private final ScheduledExecutorService deadlines =
      Executors.newSingleThreadScheduledExecutor(
          Thread.ofPlatform().daemon().name("spanner-deadline").factory());

  SpannerBalanceStore(DatabaseClient database, SpannerProperties properties) {
    this.database = database;
    this.properties = properties;
  }

  /**
   * Applies an event unless the row already reflects it or something newer. The version check and
   * the write share one read-write transaction, so replays and concurrent consumers are harmless.
   */
  public boolean apply(PointsPosted event) {
    Boolean applied =
        database
            .readWriteTransaction()
            .run(
                transaction -> {
                  Struct current =
                      transaction.readRow(
                          TABLE, Key.of(event.memberId().toString()), List.of("LedgerVersion"));
                  if (current != null && current.getLong(0) >= event.ledgerVersion()) {
                    return false;
                  }
                  transaction.buffer(
                      Mutation.newInsertOrUpdateBuilder(TABLE)
                          .set("MemberId")
                          .to(event.memberId().toString())
                          .set("Tier")
                          .to(event.tier())
                          .set("PointsBalance")
                          .to(event.balanceAfter())
                          .set("LifetimePoints")
                          .to(event.lifetimePoints())
                          .set("LedgerVersion")
                          .to(event.ledgerVersion())
                          .set("ProjectedAt")
                          .to(Value.COMMIT_TIMESTAMP)
                          .build());
                  return true;
                });
    return Boolean.TRUE.equals(applied);
  }

  /** Strong read with a hard deadline, so that a slow Spanner cannot stall the caller. */
  public Optional<BalanceView> find(UUID memberId) {
    try (var deadline =
        Context.current()
            .withDeadlineAfter(
                properties.readTimeout().toMillis(), TimeUnit.MILLISECONDS, deadlines)) {
      Context previous = deadline.attach();
      try {
        Struct row = database.singleUse().readRow(TABLE, Key.of(memberId.toString()), COLUMNS);
        return Optional.ofNullable(row).map(found -> toView(memberId, found));
      } finally {
        deadline.detach(previous);
      }
    }
  }

  private static BalanceView toView(UUID memberId, Struct row) {
    Timestamp projectedAt = row.getTimestamp("ProjectedAt");
    return new BalanceView(
        memberId,
        Tier.valueOf(row.getString("Tier")),
        row.getLong("PointsBalance"),
        row.getLong("LifetimePoints"),
        row.getLong("LedgerVersion"),
        Instant.ofEpochSecond(projectedAt.getSeconds(), projectedAt.getNanos()),
        Source.SPANNER);
  }

  @PreDestroy
  void shutdown() {
    deadlines.shutdownNow();
  }
}
