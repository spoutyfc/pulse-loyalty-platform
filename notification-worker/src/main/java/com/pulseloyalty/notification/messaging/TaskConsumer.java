package com.pulseloyalty.notification.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.function.Consumer;
import org.springframework.amqp.core.Message;
import org.springframework.stereotype.Component;

/** Parses a task, runs its handler, and routes any failure. */
@Component
public class TaskConsumer {

  private final ObjectMapper objectMapper;
  private final FailureRouter failures;

  TaskConsumer(ObjectMapper objectMapper, FailureRouter failures) {
    this.objectMapper = objectMapper;
    this.failures = failures;
  }

  public <T> void consume(Message message, Class<T> type, Consumer<T> handler) {
    try {
      handler.accept(parse(message, type));
    } catch (RuntimeException e) {
      failures.route(message, e);
    }
  }

  private <T> T parse(Message message, Class<T> type) {
    try {
      return objectMapper.readValue(message.getBody(), type);
    } catch (IOException e) {
      throw new PermanentFailureException("Unreadable " + type.getSimpleName(), e);
    }
  }
}
