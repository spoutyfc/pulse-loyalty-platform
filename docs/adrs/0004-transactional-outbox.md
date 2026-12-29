# 0004: A transactional outbox instead of dual writes

Status: accepted

## Context

A purchase must change the ledger and be announced to Kafka and RabbitMQ. Writing to the database and then to a broker leaves a gap: if the process dies in between, points exist that no other system hears about. No transaction spans Oracle and the brokers.

## Decision

The service writes outgoing messages to `outbox_message` in the same Oracle transaction as the ledger entry. A relay reads them in order, publishes them, and marks them published once the broker has confirmed.

- One lease row per transport, taken with `FOR UPDATE SKIP LOCKED`, keeps a single relay active across instances. If that instance dies, its lock is released.
- Kafka and RabbitMQ have separate leases, so one outage does not delay the other.
- The W3C `traceparent` is stored with the message, so a trace continues across the gap.

## Consequences

- No event is lost, and none is published for a transaction that rolled back.
- Delivery is at least once. Every consumer deduplicates: by ledger version, by order and promotion, or by task id.
- Purchases keep working while the brokers are down. The backlog drains afterwards.
- Polling adds up to 200 ms of latency, and the relay is limited to one instance per transport. The limit is acceptable because it publishes in batches of 200.

## Alternatives

- **Change data capture with Debezium.** No polling and higher throughput, but it needs Kafka Connect and LogMiner privileges on Oracle. It can read the same table later without changes to the services.
- **Kafka transactions.** Atomic within Kafka only; Oracle remains outside.
- **Oracle Transactional Event Queues.** Transactional with the ledger, but it couples every consumer to Oracle.
