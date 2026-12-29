package com.pulseloyalty.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.spanner.ErrorCode;
import com.google.cloud.spanner.SpannerExceptionFactory;
import com.pulseloyalty.commons.events.BonusAwardRequested;
import com.pulseloyalty.commons.events.Topics;
import com.pulseloyalty.commons.messaging.TaskRouting;
import com.pulseloyalty.core.balance.SpannerBalanceStore;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.containers.SpannerEmulatorContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.oracle.OracleContainer;
import org.testcontainers.utility.DockerImageName;

/** Exercises the service against real Oracle, Spanner emulator, Kafka and RabbitMQ containers. */
@SpringBootTest(
    webEnvironment = WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "spring.profiles.active=plain",
      "pulse.spanner.read-timeout=5s"
    })
@AutoConfigureObservability
@Import(LoyaltyCoreIT.Containers.class)
@DirtiesContext
class LoyaltyCoreIT {

  @TestConfiguration(proxyBeanMethods = false)
  static class Containers {

    @Bean
    @ServiceConnection
    OracleContainer oracle() {
      return new OracleContainer("gvenzl/oracle-free:23-slim-faststart")
          .withStartupTimeout(Duration.ofMinutes(4));
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafka() {
      return new KafkaContainer("apache/kafka:3.9.1");
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbit() {
      return new RabbitMQContainer("rabbitmq:4.1-management");
    }

    @Bean
    SpannerEmulatorContainer spannerEmulator() {
      return new SpannerEmulatorContainer(
          DockerImageName.parse("gcr.io/cloud-spanner-emulator/emulator:1.5.45"));
    }

    @Bean
    DynamicPropertyRegistrar spannerProperties(SpannerEmulatorContainer spanner) {
      return registry ->
          registry.add("pulse.spanner.emulator-host", spanner::getEmulatorGrpcEndpoint);
    }

    @Bean
    Queue testTaskQueue() {
      return new Queue("test.tasks");
    }

    @Bean
    Binding testTaskBinding(Queue testTaskQueue, TopicExchange taskExchange) {
      return BindingBuilder.bind(testTaskQueue).to(taskExchange).with("#");
    }
  }

  @Autowired private TestRestTemplate rest;
  @Autowired private JdbcClient jdbc;
  @Autowired private RabbitTemplate rabbit;
  @Autowired private RabbitAdmin rabbitAdmin;
  @Autowired private KafkaTemplate<String, String> kafka;
  @Autowired private KafkaContainer kafkaContainer;
  @Autowired private ObjectMapper json;
  @MockitoSpyBean private SpannerBalanceStore balances;

  @Test
  void purchaseReachesOracleKafkaAndSpanner() {
    UUID member = enroll();

    var response = purchase(member, "key-1", "order-" + member, 12_550);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    assertThat(response.getBody().get("points").asLong()).isEqualTo(125);
    awaitProjectedVersion(member, 1);
    assertThat(get("/api/v1/members/" + member + "/balance").get("pointsBalance").asLong())
        .isEqualTo(125);
    ConsumerRecord<String, String> event = firstRecord(Topics.PURCHASES, member);
    assertThat(event.value()).contains("\"orderId\":\"order-" + member + "\"");
    assertThat(event.headers().lastHeader("eventId")).isNotNull();
  }

  /** Uses a plain client because TestRestTemplate would replace the traceparent with its own. */
  @Test
  void traceContextSurvivesTheOutbox() throws Exception {
    UUID member = enroll();
    String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
    var request =
        HttpRequest.newBuilder(
                URI.create(rest.getRootUri() + "/api/v1/members/" + member + "/purchases"))
            .header("Content-Type", "application/json")
            .header("Idempotency-Key", "key-1")
            .header("traceparent", "00-" + traceId + "-00f067aa0ba902b7-01")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    json.writeValueAsString(purchaseBody("order-" + member, 5_000))))
            .build();

    try (var client = HttpClient.newHttpClient()) {
      assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode())
          .isEqualTo(201);
    }

    ConsumerRecord<String, String> event = firstRecord(Topics.PURCHASES, member);
    String traceparent =
        new String(event.headers().lastHeader("traceparent").value(), StandardCharsets.UTF_8);
    assertThat(traceparent).contains(traceId);
  }

  @Test
  void retryWithTheSameKeyReplaysTheFirstResponse() {
    UUID member = enroll();
    var first = purchase(member, "key-1", "order-" + member, 10_000);

    var second = purchase(member, "key-1", "order-" + member, 10_000);
    var conflicting = purchase(member, "key-1", "other-" + member, 10_000);
    var sameOrderNewKey = purchase(member, "key-2", "order-" + member, 10_000);

    assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(second.getHeaders().getFirst("Idempotency-Replayed")).isEqualTo("true");
    assertThat(second.getBody()).isEqualTo(first.getBody());
    assertThat(conflicting.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    assertThat(sameOrderNewKey.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(ledgerSize(member)).isEqualTo(1);
  }

  @Test
  void concurrentRedemptionsCannotOverdraw() throws Exception {
    UUID member = enroll();
    purchase(member, "earn", "order-" + member, 100_000);

    List<Callable<HttpStatus>> attempts =
        IntStream.range(0, 20)
            .<Callable<HttpStatus>>mapToObj(i -> () -> redeem(member, "redeem-" + i, 100))
            .toList();
    List<HttpStatus> results;
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      results = executor.invokeAll(attempts).stream().map(Future::resultNow).toList();
    }

    assertThat(results).filteredOn(HttpStatus.CREATED::equals).hasSize(10);
    assertThat(results).filteredOn(HttpStatus.CONFLICT::equals).hasSize(10);
    assertThat(
            jdbc.sql("SELECT points_balance FROM loyalty_account WHERE member_id = :id")
                .param("id", raw(member))
                .query(Long.class)
                .single())
        .isZero();
  }

  @Test
  void redeliveredBonusRequestIsPostedOnce() throws Exception {
    UUID member = enroll();
    var request =
        new BonusAwardRequested(
            UUID.randomUUID(), member, "order-" + member, "SUMMER", "Summer", 300, Instant.now());
    String payload = json.writeValueAsString(request);

    kafka.send(Topics.BONUS_AWARDS, member.toString(), payload).get();
    kafka.send(Topics.BONUS_AWARDS, member.toString(), payload).get();
    // A later event on the same key proves that both copies have been consumed.
    var marker =
        new BonusAwardRequested(
            UUID.randomUUID(), member, "marker-" + member, "MARKER", "Marker", 1, Instant.now());
    kafka.send(Topics.BONUS_AWARDS, member.toString(), json.writeValueAsString(marker)).get();

    await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(() -> assertThat(ledgerSize(member)).isEqualTo(2));
    JsonNode history = get("/api/v1/members/" + member + "/transactions");
    assertThat(history.at("/items/0/balanceAfter").asLong()).isEqualTo(301);
  }

  @Test
  void unreadableBonusRequestGoesToTheDeadLetterTopic() throws Exception {
    String key = UUID.randomUUID().toString();

    kafka.send(Topics.BONUS_AWARDS, key, "{not json").get();

    var record = firstRecord(Topics.BONUS_AWARDS + Topics.DEAD_LETTER_SUFFIX, UUID.fromString(key));
    assertThat(record.value()).isEqualTo("{not json");
  }

  /**
   * Longer than the bounded retries, so a consumer that treats outages as bad records fails this.
   */
  @Test
  void projectionCatchesUpAfterASpannerOutage() {
    UUID member = enroll();
    purchase(member, "key-1", "first-" + member, 1_000);
    awaitProjectedVersion(member, 1);
    Mockito.doThrow(SpannerExceptionFactory.newSpannerException(ErrorCode.UNAVAILABLE, "outage"))
        .when(balances)
        .apply(ArgumentMatchers.any());

    purchase(member, "key-2", "second-" + member, 1_000);
    Mockito.verify(balances, Mockito.timeout(30_000).atLeast(8))
        .apply(ArgumentMatchers.argThat(event -> event.ledgerVersion() == 2));
    Mockito.doCallRealMethod().when(balances).apply(ArgumentMatchers.any());

    awaitProjectedVersion(member, 2);
  }

  @Test
  void largeRedemptionQueuesAFraudReview() {
    UUID member = enroll();
    purchase(member, "earn", "order-" + member, 1_500_000);

    assertThat(redeem(member, "redeem", 12_000)).isEqualTo(HttpStatus.CREATED);

    await()
        .atMost(Duration.ofSeconds(20))
        .until(
            () -> {
              var message = rabbit.receive("test.tasks", 500);
              return message != null
                  && TaskRouting.FRAUD_REVIEW.equals(
                      message.getMessageProperties().getReceivedRoutingKey())
                  && new String(message.getBody(), StandardCharsets.UTF_8)
                      .contains(member.toString());
            });
  }

  @Test
  void unroutableTaskStaysInTheOutboxUntilAQueueIsBound() {
    var binding =
        BindingBuilder.bind(new Queue("test.tasks"))
            .to(new TopicExchange(TaskRouting.TASK_EXCHANGE))
            .with("#");
    rabbitAdmin.removeBinding(binding);
    try {
      UUID member = enroll();
      await()
          .during(Duration.ofSeconds(1))
          .atMost(Duration.ofSeconds(5))
          .until(() -> pendingRabbitMessages(member) == 1);

      rabbitAdmin.declareBinding(binding);

      await().atMost(Duration.ofSeconds(20)).until(() -> pendingRabbitMessages(member) == 0);
    } finally {
      rabbitAdmin.declareBinding(binding);
    }
  }

  @Test
  void ledgerEntriesCannotBeChanged() {
    UUID member = enroll();
    purchase(member, "key-1", "order-" + member, 10_000);

    assertThatThrownBy(
            () ->
                jdbc.sql("UPDATE ledger_entry SET points = 1 WHERE member_id = :id")
                    .param("id", raw(member))
                    .update())
        .hasMessageContaining("append-only");
  }

  @Test
  void historyIsPagedNewestFirst() {
    UUID member = enroll();
    for (int i = 1; i <= 3; i++) {
      purchase(member, "key-" + i, "order-" + i + "-" + member, 1_000);
    }

    JsonNode first = get("/api/v1/members/" + member + "/transactions?limit=2");
    JsonNode second =
        get(
            "/api/v1/members/%s/transactions?limit=2&cursor=%s"
                .formatted(member, first.get("nextCursor").asText()));

    assertThat(first.at("/items/0/ledgerVersion").asLong()).isEqualTo(3);
    assertThat(first.get("items")).hasSize(2);
    assertThat(second.get("items")).hasSize(1);
    assertThat(second.get("nextCursor").isNull()).isTrue();
  }

  @Test
  void emailAddressesAreUniqueIgnoringCase() {
    String email = UUID.randomUUID() + "@example.com";
    enroll(email);

    var duplicate = enroll(email.toUpperCase());

    assertThat(duplicate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(duplicate.getBody().get("code").asText()).isEqualTo("EMAIL_ALREADY_ENROLLED");
  }

  private void awaitProjectedVersion(UUID member, long version) {
    await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(
            () -> {
              JsonNode balance = get("/api/v1/members/" + member + "/balance");
              assertThat(balance.get("source").asText()).isEqualTo("SPANNER");
              assertThat(balance.get("ledgerVersion").asLong()).isEqualTo(version);
            });
  }

  private UUID enroll() {
    var response = enroll(UUID.randomUUID() + "@example.com");
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    return UUID.fromString(response.getBody().get("id").asText());
  }

  private ResponseEntity<JsonNode> enroll(String email) {
    return rest.postForEntity(
        "/api/v1/members",
        Map.of("email", email, "firstName", "Ada", "lastName", "Lovelace"),
        JsonNode.class);
  }

  private ResponseEntity<JsonNode> purchase(UUID member, String key, String order, long cents) {
    return rest.exchange(
        "/api/v1/members/{id}/purchases",
        HttpMethod.POST,
        new HttpEntity<>(purchaseBody(order, cents), headers(key)),
        JsonNode.class,
        member);
  }

  private static Map<String, Object> purchaseBody(String order, long cents) {
    return Map.of(
        "orderId",
        order,
        "channel",
        "WEB",
        "currency",
        "USD",
        "items",
        List.of(Map.of("sku", "SKU-1", "quantity", 1, "unitPriceCents", cents)));
  }

  private HttpStatus redeem(UUID member, String key, long points) {
    var response =
        rest.exchange(
            "/api/v1/members/{id}/redemptions",
            HttpMethod.POST,
            new HttpEntity<>(Map.of("points", points, "rewardCode", "GIFT"), headers(key)),
            JsonNode.class,
            member);
    return HttpStatus.valueOf(response.getStatusCode().value());
  }

  private static HttpHeaders headers(String idempotencyKey) {
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    headers.set("Idempotency-Key", idempotencyKey);
    return headers;
  }

  private JsonNode get(String path) {
    return rest.getForObject(path, JsonNode.class);
  }

  private long ledgerSize(UUID member) {
    return jdbc.sql("SELECT COUNT(*) FROM ledger_entry WHERE member_id = :id")
        .param("id", raw(member))
        .query(Long.class)
        .single();
  }

  private long pendingRabbitMessages(UUID member) {
    return jdbc.sql(
            """
            SELECT COUNT(*) FROM outbox_message
            WHERE transport = 'RABBITMQ' AND published_at IS NULL AND message_key = :key
            """)
        .param("key", member.toString())
        .query(Long.class)
        .single();
  }

  private static byte[] raw(UUID id) {
    return ByteBuffer.allocate(16)
        .putLong(id.getMostSignificantBits())
        .putLong(id.getLeastSignificantBits())
        .array();
  }

  private ConsumerRecord<String, String> firstRecord(String topic, UUID key) {
    var config =
        KafkaTestUtils.consumerProps(
            kafkaContainer.getBootstrapServers(), UUID.randomUUID().toString(), "false");
    config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
    var factory =
        new DefaultKafkaConsumerFactory<>(
            config, new StringDeserializer(), new StringDeserializer());
    try (var consumer = factory.createConsumer()) {
      consumer.subscribe(List.of(topic));
      long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
      while (System.nanoTime() < deadline) {
        for (var record : consumer.poll(Duration.ofMillis(250))) {
          if (key.toString().equals(record.key())) {
            return record;
          }
        }
      }
      throw new AssertionError("No record with key " + key + " on " + topic);
    }
  }
}
