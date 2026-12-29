package com.pulseloyalty.promo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulseloyalty.commons.events.BonusAwardRequested;
import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.commons.events.PurchaseRecorded.LineItem;
import com.pulseloyalty.commons.events.Topics;
import com.pulseloyalty.promo.evaluation.PromotionEvaluationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.kafka.KafkaContainer;

/** Exercises the service against real MongoDB and Kafka containers, using the demo data. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "spring.profiles.active=plain",
      "pulse.demo-data.enabled=true"
    })
@Import(PromoEngineIT.Containers.class)
@DirtiesContext
class PromoEngineIT {

  @TestConfiguration(proxyBeanMethods = false)
  static class Containers {

    @Bean
    @ServiceConnection
    MongoDBContainer mongoContainer() {
      return new MongoDBContainer("mongo:7.0");
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
      return new KafkaContainer("apache/kafka:3.9.1");
    }
  }

  @Autowired private KafkaTemplate<String, String> kafka;
  @Autowired private KafkaContainer kafkaContainer;
  @Autowired private PromotionEvaluationRepository evaluations;
  @Autowired private TestRestTemplate rest;
  @Autowired private ObjectMapper json;

  @Test
  void matchingPurchaseRequestsOneBonusPerPromotionDespiteRedelivery() throws Exception {
    var purchase = purchase(new LineItem("COF-ETH-1KG", 3, 4_000));
    String payload = json.writeValueAsString(purchase);

    kafka.send(Topics.PURCHASES, purchase.memberId().toString(), payload).get();
    kafka.send(Topics.PURCHASES, purchase.memberId().toString(), payload).get();
    // Same key, so once this is evaluated both copies above have been consumed.
    var marker = purchase(purchase.memberId(), new LineItem("HOM-KETTLE", 1, 100));
    kafka
        .send(Topics.PURCHASES, purchase.memberId().toString(), json.writeValueAsString(marker))
        .get();

    await().atMost(Duration.ofSeconds(20)).until(() -> evaluations.existsById(marker.eventId()));
    assertThat(bonusRequestsFor(purchase.memberId()))
        .extracting(BonusAwardRequested::promotionCode, BonusAwardRequested::bonusPoints)
        .containsExactly(tuple("COFFEE-5X", 600L), tuple("SPEND-100", 250L));
    var evaluation = evaluations.findById(purchase.eventId()).orElseThrow();
    assertThat(evaluation.purchase()).isEqualTo(purchase);
    assertThat(evaluation.awards()).hasSize(2);
  }

  @Test
  void createdPromotionRoundTripsThroughMongo() {
    String body =
        """
        {"code":"HOME-VIP","name":"Home VIP","description":"Home goods for Platinum",
         "validFrom":"2020-01-01T00:00:00Z","validTo":"2099-01-01T00:00:00Z",
         "priority":1,"stackable":false,
         "conditions":[{"type":"TIER_IN","tiers":["PLATINUM"]},
                       {"type":"CATEGORY_IN","categories":["home"]}],
         "reward":{"type":"FLAT_POINTS","points":500}}
        """;

    assertThat(post(body).getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(post(body).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

    var stored = rest.getForObject("/api/v1/promotions/HOME-VIP", JsonNode.class);
    assertThat(stored.at("/conditions/0/type").asText()).isEqualTo("TIER_IN");
    assertThat(stored.at("/reward/points").asLong()).isEqualTo(500);
    assertThat(activeCodes("PLATINUM")).contains("HOME-VIP", "COFFEE-5X");
    assertThat(activeCodes("BRONZE")).contains("COFFEE-5X").doesNotContain("HOME-VIP");
  }

  @Test
  void invalidPromotionIsRejected() {
    String body =
        """
        {"code":"BAD","name":"Bad","description":"Ends before it starts",
         "validFrom":"2030-01-01T00:00:00Z","validTo":"2020-01-01T00:00:00Z",
         "priority":1,"stackable":false,"conditions":[],
         "reward":{"type":"FLAT_POINTS","points":-5}}
        """;

    assertThat(post(body).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void catalogKeepsCategorySpecificAttributes() {
    var product = rest.getForObject("/api/v1/products/COF-ETH-1KG", JsonNode.class);

    assertThat(product.at("/attributes/roast").asText()).isEqualTo("light");
    assertThat(rest.getForEntity("/api/v1/products/NOPE", JsonNode.class).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
  }

  private List<String> activeCodes(String tier) {
    return rest.getForObject("/api/v1/promotions/active?tier=" + tier, JsonNode.class)
        .findValuesAsText("code");
  }

  private ResponseEntity<JsonNode> post(String body) {
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return rest.postForEntity(
        "/api/v1/promotions", new HttpEntity<>(body, headers), JsonNode.class);
  }

  private List<BonusAwardRequested> bonusRequestsFor(UUID member) throws Exception {
    var config =
        KafkaTestUtils.consumerProps(
            kafkaContainer.getBootstrapServers(), UUID.randomUUID().toString(), "false");
    config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    var factory =
        new DefaultKafkaConsumerFactory<>(
            config, new StringDeserializer(), new StringDeserializer());
    List<BonusAwardRequested> found = new ArrayList<>();
    try (var consumer = factory.createConsumer()) {
      consumer.subscribe(List.of(Topics.BONUS_AWARDS));
      long deadline = System.nanoTime() + Duration.ofSeconds(8).toNanos();
      while (System.nanoTime() < deadline) {
        for (var record : consumer.poll(Duration.ofMillis(250))) {
          if (member.toString().equals(record.key())) {
            found.add(json.readValue(record.value(), BonusAwardRequested.class));
          }
        }
      }
    }
    return found;
  }

  private static PurchaseRecorded purchase(LineItem item) {
    return purchase(UUID.randomUUID(), item);
  }

  private static PurchaseRecorded purchase(UUID member, LineItem item) {
    return new PurchaseRecorded(
        UUID.randomUUID(),
        member,
        "order-" + UUID.randomUUID(),
        "BRONZE",
        "WEB",
        "USD",
        item.totalCents(),
        item.totalCents() / 100,
        List.of(item),
        Instant.ofEpochMilli(System.currentTimeMillis()));
  }
}
