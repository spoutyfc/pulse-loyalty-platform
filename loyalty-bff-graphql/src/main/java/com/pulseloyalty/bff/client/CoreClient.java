package com.pulseloyalty.bff.client;

import com.pulseloyalty.bff.BffProperties;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * REST client for loyalty-core-service.
 *
 * <p>Purchases and redemptions are retried like reads because the core service replays them by
 * idempotency key. Enrolment has no key, so it is not retried.
 */
@Component
@CircuitBreaker(name = "core")
public class CoreClient {

  private static final String SERVICE = "loyalty-core-service";

  public record Member(
      UUID id, String email, String firstName, String lastName, String tier, Instant enrolledAt) {}

  public record Balance(
      long pointsBalance, long lifetimePoints, long ledgerVersion, Instant asOf) {}

  public record Transaction(
      UUID id,
      String type,
      long points,
      long balanceAfter,
      String description,
      Instant occurredAt) {}

  public record TransactionPage(List<Transaction> items, Long nextCursor) {}

  public record TransactionReceipt(
      UUID transactionId,
      String type,
      long points,
      long balanceAfter,
      long ledgerVersion,
      String tier,
      Instant occurredAt) {}

  public record Enrollment(String email, String firstName, String lastName) {}

  public record Purchase(String orderId, String channel, String currency, List<Item> items) {

    public record Item(String sku, int quantity, long unitPriceCents) {}
  }

  public record Redemption(long points, String rewardCode) {}

  private final RestClient http;

  CoreClient(RestClient.Builder builder, BffProperties properties) {
    this.http =
        builder
            .baseUrl(properties.coreUrl().toString())
            .defaultStatusHandler(
                HttpStatusCode::isError,
                (request, response) -> DownstreamErrors.raise(SERVICE, response))
            .build();
  }

  @Retry(name = "core")
  public Member member(UUID id) {
    return get(Member.class, "/api/v1/members/{id}", id);
  }

  @Retry(name = "core")
  public Balance balance(UUID memberId) {
    return get(Balance.class, "/api/v1/members/{id}/balance", memberId);
  }

  @Retry(name = "core")
  public TransactionPage transactions(UUID memberId, int first, Long after) {
    return DownstreamErrors.translate(
        SERVICE,
        () ->
            http.get()
                .uri(
                    uri -> {
                      uri.path("/api/v1/members/{id}/transactions").queryParam("limit", first);
                      if (after != null) {
                        uri.queryParam("cursor", after);
                      }
                      return uri.build(memberId);
                    })
                .retrieve()
                .body(TransactionPage.class));
  }

  public Member enroll(Enrollment enrollment) {
    return DownstreamErrors.translate(
        SERVICE,
        () ->
            http.post()
                .uri("/api/v1/members")
                .contentType(MediaType.APPLICATION_JSON)
                .body(enrollment)
                .retrieve()
                .body(Member.class));
  }

  @Retry(name = "core")
  public TransactionReceipt purchase(UUID memberId, String idempotencyKey, Purchase purchase) {
    return post("/api/v1/members/{id}/purchases", memberId, idempotencyKey, purchase);
  }

  @Retry(name = "core")
  public TransactionReceipt redeem(UUID memberId, String idempotencyKey, Redemption redemption) {
    return post("/api/v1/members/{id}/redemptions", memberId, idempotencyKey, redemption);
  }

  private <T> T get(Class<T> type, String path, UUID id) {
    return DownstreamErrors.translate(
        SERVICE, () -> http.get().uri(path, id).retrieve().body(type));
  }

  private TransactionReceipt post(String path, UUID id, String idempotencyKey, Object body) {
    return DownstreamErrors.translate(
        SERVICE,
        () ->
            http.post()
                .uri(path, id)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(TransactionReceipt.class));
  }
}
