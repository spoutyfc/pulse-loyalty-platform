# 0001: Kafka carries events, RabbitMQ carries tasks

Status: accepted

## Context

The core service sends two kinds of message:

- **Events** state a fact: "member X earned 120 points". Several consumers need them, new consumers will want the history, and one member's events must stay in order.
- **Tasks** ask for work: "send this email", "review this redemption". Exactly one worker should do each. A slow task must not hold up the next one, and a failed one needs a delayed retry.

## Decision

Events go to Kafka, keyed by member id. Tasks go to RabbitMQ quorum queues.

| Need | Kafka | RabbitMQ |
| --- | --- | --- |
| Several independent readers, replay | Built in: each group keeps its own offset | Needs one queue per reader, and messages are gone once consumed |
| Order per member | Built in: one partition per key | Lost as soon as there are competing consumers |
| Delayed retry of one message | Blocks the partition, or needs extra retry topics | TTL queues that dead-letter back to the work queue |
| Acknowledging messages one by one | No, offsets move in order | Yes |

## Consequences

- Two brokers to run and monitor. This is the main cost. A smaller team could start with Kafka alone.
- Each has its own failure path: `.dlt` topics in Kafka, `.dlq` queues in RabbitMQ.
- Consumers of both must be idempotent, because both deliver at least once.

## Alternatives

- **Kafka only.** One broker, but tiered delays need a topic and a pausing consumer per delay.
- **RabbitMQ only.** RabbitMQ streams offer replay, but Kafka's ecosystem for events (Connect, stream processing) is much larger.
- **Google Pub/Sub.** Less to operate, but ties local development and OpenShift deployments to Google Cloud.
