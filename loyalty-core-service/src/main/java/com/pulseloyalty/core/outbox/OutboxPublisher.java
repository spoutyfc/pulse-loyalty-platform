package com.pulseloyalty.core.outbox;

import java.util.concurrent.CompletableFuture;

/** Sends one message to one broker. The future completes only after the broker has accepted it. */
interface OutboxPublisher {

  OutboxMessage.Transport transport();

  CompletableFuture<Void> publish(OutboxMessage message);
}
