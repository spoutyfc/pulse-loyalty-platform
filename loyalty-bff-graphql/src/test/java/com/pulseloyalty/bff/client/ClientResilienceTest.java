package com.pulseloyalty.bff.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.pulseloyalty.bff.client.CoreClient.Enrollment;
import com.pulseloyalty.bff.client.CoreClient.Redemption;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Verifies retry, circuit breaking and error translation over real HTTP. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "spring.profiles.active=plain",
      "spring.http.client.read-timeout=500ms",
      "resilience4j.retry.configs.default.wait-duration=5ms"
    })
class ClientResilienceTest {

  private static final UUID ID = UUID.randomUUID();
  private static final String RECEIPT =
      """
      {"transactionId":"%s","memberId":"%s","type":"BURN","points":-5,"balanceAfter":1,
       "ledgerVersion":2,"tier":"BRONZE","occurredAt":"2026-01-01T00:00:00Z"}
      """
          .formatted(UUID.randomUUID(), ID);

  @RegisterExtension
  static final WireMockExtension SERVER =
      WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

  @DynamicPropertySource
  static void downstream(DynamicPropertyRegistry registry) {
    registry.add("pulse.bff.core-url", SERVER::baseUrl);
    registry.add("pulse.bff.promo-url", SERVER::baseUrl);
  }

  @Autowired private CoreClient core;
  @Autowired private PromotionClient promotions;
  @Autowired private CircuitBreakerRegistry breakers;

  @BeforeEach
  void closeBreakers() {
    breakers.getAllCircuitBreakers().forEach(CircuitBreaker::reset);
  }

  @Test
  void redemptionIsRetriedWithTheSameIdempotencyKey() {
    SERVER.stubFor(
        post(anyUrl()).inScenario("flaky").willReturn(serverError()).willSetStateTo("recovered"));
    SERVER.stubFor(
        post(anyUrl())
            .inScenario("flaky")
            .whenScenarioStateIs("recovered")
            .willReturn(okJson(RECEIPT)));

    var receipt = core.redeem(ID, "key-1", new Redemption(5, "GIFT"));

    assertThat(receipt.points()).isEqualTo(-5);
    SERVER.verify(2, postRequestedFor(anyUrl()).withHeader("Idempotency-Key", equalTo("key-1")));
  }

  @Test
  void enrolmentIsNotRetried() {
    SERVER.stubFor(post(anyUrl()).willReturn(serverError()));

    assertThatThrownBy(() -> core.enroll(new Enrollment("ada@example.com", "Ada", "Lovelace")))
        .isInstanceOf(DownstreamUnavailableException.class);

    SERVER.verify(1, postRequestedFor(anyUrl()));
  }

  @Test
  void rejectionKeepsTheProblemCodeAndIsNotRetried() {
    SERVER.stubFor(
        post(anyUrl())
            .willReturn(
                aResponse()
                    .withStatus(409)
                    .withHeader("Content-Type", "application/problem+json")
                    .withBody("{\"code\":\"INSUFFICIENT_POINTS\",\"detail\":\"Not enough\"}")));

    assertThatThrownBy(() -> core.redeem(ID, "key-1", new Redemption(5, "GIFT")))
        .isInstanceOfSatisfying(
            DownstreamRejectedException.class,
            e -> assertThat(e.code()).isEqualTo("INSUFFICIENT_POINTS"));

    SERVER.verify(1, postRequestedFor(anyUrl()));
  }

  @Test
  void slowServiceTimesOut() {
    SERVER.stubFor(get(anyUrl()).willReturn(okJson("[]").withFixedDelay(2_000)));

    assertThatThrownBy(() -> promotions.active("GOLD"))
        .isInstanceOf(DownstreamUnavailableException.class);
  }

  @Test
  void breakerOpensAfterRepeatedFailuresAndStopsCalling() {
    SERVER.stubFor(get(anyUrl()).willReturn(serverError()));
    for (int i = 0; i < 10; i++) {
      assertThatThrownBy(() -> promotions.active(null)).isInstanceOf(RuntimeException.class);
    }
    int callsBefore = SERVER.findAll(getRequestedFor(urlPathMatching("/.*"))).size();

    assertThatThrownBy(() -> promotions.active(null)).isInstanceOf(CallNotPermittedException.class);

    assertThat(SERVER.findAll(getRequestedFor(urlPathMatching("/.*")))).hasSize(callsBefore);
  }
}
