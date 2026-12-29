package com.pulseloyalty.commons.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import net.logstash.logback.encoder.LogstashEncoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class SplunkHecAppenderTest {

  private record Call(String path, String authorization, String body) {}

  private final List<Call> calls = new CopyOnWriteArrayList<>();
  private final ConcurrentLinkedDeque<Integer> statuses = new ConcurrentLinkedDeque<>();
  private final LoggerContext context = new LoggerContext();
  private HttpServer splunk;
  private SplunkHecAppender appender;
  private Logger logger;

  @BeforeEach
  void startCollector() throws Exception {
    splunk = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    splunk.createContext(
        "/",
        exchange -> {
          String body =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          calls.add(
              new Call(
                  exchange.getRequestURI().getPath(),
                  exchange.getRequestHeaders().getFirst("Authorization"),
                  body));
          Integer status = statuses.poll();
          exchange.sendResponseHeaders(status == null ? 200 : status, -1);
          exchange.close();
        });
    splunk.start();

    context.setMDCAdapter(MDC.getMDCAdapter());
    var encoder = new LogstashEncoder();
    encoder.setContext(context);
    encoder.start();
    appender = new SplunkHecAppender();
    appender.setContext(context);
    appender.setEncoder(encoder);
    appender.setUrl("http://127.0.0.1:" + splunk.getAddress().getPort() + "/");
    appender.setToken("test-token");
    appender.setIndex("loyalty");
    appender.setFlushIntervalMillis(20);
    appender.setRetryBackoffMillis(5);
    appender.start();
    logger = context.getLogger("test");
    logger.setLevel(Level.INFO);
    logger.addAppender(appender);
  }

  @AfterEach
  void stopCollector() {
    appender.stop();
    splunk.stop(0);
  }

  @Test
  void wrapsEachEventInAnAuthenticatedHecEnvelope() throws Exception {
    try (var ignored = MDC.putCloseable("traceId", "abc123")) {
      logger.info("points \"posted\"");
    }

    await().until(() -> !calls.isEmpty());
    Call call = calls.getFirst();
    assertThat(call.path()).isEqualTo("/services/collector/event");
    assertThat(call.authorization()).isEqualTo("Splunk test-token");
    JsonNode envelope = new ObjectMapper().readTree(call.body());
    assertThat(envelope.get("index").asText()).isEqualTo("loyalty");
    assertThat(envelope.get("time").asDouble()).isPositive();
    assertThat(envelope.at("/event/message").asText()).isEqualTo("points \"posted\"");
    assertThat(envelope.at("/event/traceId").asText()).isEqualTo("abc123");
  }

  @Test
  void retriesServerErrors() {
    statuses.add(503);

    logger.info("retry me");

    await().until(() -> calls.size() == 2);
    assertThat(calls.get(1).body()).isEqualTo(calls.get(0).body());
    assertThat(appender.droppedEvents()).isZero();
  }

  @Test
  void dropsRatherThanRetriesRejectedBatches() {
    statuses.add(403);

    logger.info("bad token");

    await().until(() -> appender.droppedEvents() == 1);
    assertThat(calls).hasSize(1);
  }

  @Test
  void flushesQueuedEventsOnStop() {
    for (int i = 0; i < 500; i++) {
      logger.info("event {}", i);
    }

    appender.stop();

    long delivered = calls.stream().mapToLong(call -> call.body().lines().count()).sum();
    assertThat(delivered).isEqualTo(500);
  }

  @Test
  void staysDisabledWithoutAToken() {
    var unconfigured = new SplunkHecAppender();
    unconfigured.setContext(context);
    unconfigured.setUrl("http://127.0.0.1:1");

    unconfigured.start();

    assertThat(unconfigured.isStarted()).isFalse();
  }
}
