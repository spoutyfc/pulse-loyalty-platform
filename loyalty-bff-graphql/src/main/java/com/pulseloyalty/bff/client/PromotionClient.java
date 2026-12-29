package com.pulseloyalty.bff.client;

import com.pulseloyalty.bff.BffProperties;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.time.Instant;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** REST client for promo-engine-service. */
@Component
@CircuitBreaker(name = "promotions")
public class PromotionClient {

  private static final String SERVICE = "promo-engine-service";

  public record Promotion(String code, String name, String description, Instant validTo) {}

  private final RestClient http;

  PromotionClient(RestClient.Builder builder, BffProperties properties) {
    this.http =
        builder
            .baseUrl(properties.promoUrl().toString())
            .defaultStatusHandler(
                HttpStatusCode::isError,
                (request, response) -> DownstreamErrors.raise(SERVICE, response))
            .build();
  }

  /**
   * @param tier limits the result to promotions open to this tier; null means all
   */
  @Retry(name = "promotions")
  public List<Promotion> active(String tier) {
    return DownstreamErrors.translate(
        SERVICE,
        () ->
            http.get()
                .uri(
                    uri -> {
                      uri.path("/api/v1/promotions/active");
                      if (tier != null) {
                        uri.queryParam("tier", tier);
                      }
                      return uri.build();
                    })
                .retrieve()
                .body(new ParameterizedTypeReference<>() {}));
  }
}
