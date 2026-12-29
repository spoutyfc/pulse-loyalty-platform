package com.pulseloyalty.commons.logging;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import ch.qos.logback.core.encoder.Encoder;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ships log events to a Splunk HTTP Event Collector in batches from a background thread.
 *
 * <p>Logging must never slow down or break a request, so a full queue drops the event and a failed
 * batch is dropped after {@code maxAttempts}. Both are counted and reported through Logback's
 * status manager; stdout remains the complete record.
 *
 * <p>The nested encoder must produce one JSON object per event.
 */
public class SplunkHecAppender extends UnsynchronizedAppenderBase<ILoggingEvent> {

  private Encoder<ILoggingEvent> encoder;
  private String url;
  private String token;
  private String index = "main";
  private String source = "pulse-loyalty";
  private String sourcetype = "_json";
  private String host = System.getenv().getOrDefault("HOSTNAME", "localhost");
  private int queueSize = 8192;
  private int batchSize = 200;
  private long flushIntervalMillis = 1000;
  private long retryBackoffMillis = 250;
  private int maxAttempts = 3;

  private final AtomicLong dropped = new AtomicLong();
  private BlockingQueue<String> queue;
  private HttpClient client;
  private URI endpoint;
  private Thread worker;

  @Override
  public void start() {
    if (encoder == null || isBlank(url) || isBlank(token)) {
      addError("SplunkHecAppender needs an encoder, a url and a token; appender not started");
      return;
    }
    endpoint = URI.create(url.replaceAll("/+$", "") + "/services/collector/event");
    client =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    queue = new ArrayBlockingQueue<>(queueSize);
    super.start();
    worker = Thread.ofPlatform().daemon().name("splunk-hec").start(this::drainLoop);
  }

  @Override
  public void stop() {
    if (!isStarted()) {
      return;
    }
    super.stop();
    try {
      worker.join(TimeUnit.SECONDS.toMillis(5));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    if (dropped.get() > 0) {
      addWarn("Splunk HEC appender dropped " + dropped.get() + " events");
    }
  }

  @Override
  protected void append(ILoggingEvent event) {
    if (!queue.offer(envelope(event))) {
      dropped.incrementAndGet();
    }
  }

  private String envelope(ILoggingEvent event) {
    String body = new String(encoder.encode(event), StandardCharsets.UTF_8).strip();
    return "{\"time\":%s,\"host\":%s,\"source\":%s,\"sourcetype\":%s,\"index\":%s,\"event\":%s}"
        .formatted(
            String.format(Locale.ROOT, "%.3f", event.getTimeStamp() / 1000.0),
            quote(host),
            quote(source),
            quote(sourcetype),
            quote(index),
            body);
  }

  private void drainLoop() {
    List<String> batch = new ArrayList<>(batchSize);
    while (isStarted() || !queue.isEmpty()) {
      try {
        String first = queue.poll(flushIntervalMillis, TimeUnit.MILLISECONDS);
        if (first == null) {
          continue;
        }
        batch.add(first);
        queue.drainTo(batch, batchSize - 1);
        send(batch);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      } finally {
        batch.clear();
      }
    }
  }

  private void send(List<String> batch) throws InterruptedException {
    var request =
        HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofSeconds(5))
            .header("Authorization", "Splunk " + token)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(String.join("\n", batch)))
            .build();
    for (int attempt = 1; attempt <= maxAttempts; attempt++) {
      try {
        int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        if (status < 300) {
          return;
        }
        addWarn("Splunk HEC answered HTTP " + status);
        if (status < 500 && status != 429) {
          break;
        }
      } catch (IOException e) {
        addWarn("Splunk HEC unreachable: " + e.getMessage());
      }
      if (attempt < maxAttempts) {
        Thread.sleep(retryBackoffMillis << (attempt - 1));
      }
    }
    dropped.addAndGet(batch.size());
  }

  private static String quote(String value) {
    return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  long droppedEvents() {
    return dropped.get();
  }

  public void setEncoder(Encoder<ILoggingEvent> encoder) {
    this.encoder = encoder;
  }

  public void setUrl(String url) {
    this.url = url;
  }

  public void setToken(String token) {
    this.token = token;
  }

  public void setIndex(String index) {
    this.index = index;
  }

  public void setSource(String source) {
    this.source = source;
  }

  public void setSourcetype(String sourcetype) {
    this.sourcetype = sourcetype;
  }

  public void setHost(String host) {
    this.host = host;
  }

  public void setQueueSize(int queueSize) {
    this.queueSize = queueSize;
  }

  public void setBatchSize(int batchSize) {
    this.batchSize = batchSize;
  }

  public void setFlushIntervalMillis(long flushIntervalMillis) {
    this.flushIntervalMillis = flushIntervalMillis;
  }

  public void setRetryBackoffMillis(long retryBackoffMillis) {
    this.retryBackoffMillis = retryBackoffMillis;
  }

  public void setMaxAttempts(int maxAttempts) {
    this.maxAttempts = maxAttempts;
  }
}
