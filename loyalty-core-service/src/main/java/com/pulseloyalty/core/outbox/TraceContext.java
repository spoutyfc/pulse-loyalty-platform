package com.pulseloyalty.core.outbox;

import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import java.util.HashMap;
import java.util.Map;

/**
 * Carries the W3C trace context across the outbox table. Without it the trace would end at the
 * database commit, because the relay runs later on another thread and possibly another pod.
 */
final class TraceContext {

  private static final String TRACEPARENT = "traceparent";

  private TraceContext() {}

  static String currentTraceparent() {
    Map<String, String> carrier = new HashMap<>();
    W3CTraceContextPropagator.getInstance().inject(Context.current(), carrier, Map::put);
    return carrier.get(TRACEPARENT);
  }

  static String readHeader(OutboxMessage message, String header) {
    return TRACEPARENT.equalsIgnoreCase(header) ? message.getTraceparent() : null;
  }
}
