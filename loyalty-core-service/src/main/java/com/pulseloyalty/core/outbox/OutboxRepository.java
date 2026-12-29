package com.pulseloyalty.core.outbox;

import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface OutboxRepository extends JpaRepository<OutboxMessage, Long> {

  /** Returns the transport if this transaction now holds its lease, or nothing if another does. */
  @Query(
      value =
          "SELECT transport FROM outbox_lease WHERE transport = :transport FOR UPDATE SKIP LOCKED",
      nativeQuery = true)
  List<String> tryAcquireLease(String transport);

  /** The CASE expressions match ix_outbox_pending, which contains unpublished rows only. */
  @Query(
      value =
          """
          SELECT * FROM outbox_message
          WHERE CASE WHEN published_at IS NULL THEN transport END = :transport
          ORDER BY CASE WHEN published_at IS NULL THEN outbox_id END
          FETCH FIRST :batchSize ROWS ONLY
          """,
      nativeQuery = true)
  List<OutboxMessage> findPending(String transport, int batchSize);

  @Query(
      value =
          """
          SELECT COUNT(*) FROM outbox_message
          WHERE CASE WHEN published_at IS NULL THEN transport END = :transport
          """,
      nativeQuery = true)
  long countPending(String transport);

  @Modifying
  @Query("delete from OutboxMessage m where m.publishedAt < :cutoff")
  int deletePublishedBefore(Instant cutoff);
}
