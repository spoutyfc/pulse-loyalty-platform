package com.pulseloyalty.core.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs an operation once per member and key, and replays the stored response afterwards.
 *
 * <p>The response is stored in the caller's transaction, so it exists exactly when the operation
 * took effect. The caller must hold the member's account lock: that is what makes two concurrent
 * requests with the same key run one after the other.
 */
@Component
public class IdempotencyGuard {

  public record Outcome<T>(T value, boolean replayed) {}

  private final IdempotencyRepository records;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  IdempotencyGuard(IdempotencyRepository records, ObjectMapper objectMapper, Clock clock) {
    this.records = records;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public <T> Outcome<T> once(
      UUID memberId, String key, Object request, Class<T> responseType, Supplier<T> operation) {
    try {
      String hash = hash(request);
      var id = new IdempotencyRecord.Key(memberId, key);
      var existing = records.findById(id);
      if (existing.isPresent()) {
        if (!existing.get().getRequestHash().equals(hash)) {
          throw new IdempotencyKeyReusedException();
        }
        return new Outcome<>(
            objectMapper.readValue(existing.get().getResponseBody(), responseType), true);
      }
      T response = operation.get();
      records.save(
          new IdempotencyRecord(
              id, hash, objectMapper.writeValueAsString(response), clock.instant()));
      return new Outcome<>(response, false);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Cannot serialise idempotent request or response", e);
    }
  }

  private String hash(Object request) throws JsonProcessingException {
    String canonical =
        request.getClass().getSimpleName() + objectMapper.writeValueAsString(request);
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
