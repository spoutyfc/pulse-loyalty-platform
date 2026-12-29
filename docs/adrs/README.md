# Architecture decision records

One file per decision that is expensive to reverse. Records are not edited after acceptance; a new record supersedes an old one.

| ADR | Decision |
| --- | --- |
| [0001](0001-kafka-for-events-rabbitmq-for-tasks.md) | Kafka carries events, RabbitMQ carries tasks |
| [0002](0002-one-data-store-per-access-pattern.md) | Oracle for the ledger, Spanner for balance reads, MongoDB for promotion rules |
| [0003](0003-rest-services-graphql-bff.md) | REST between services, GraphQL for customer applications |
| [0004](0004-transactional-outbox.md) | A transactional outbox instead of dual writes |
| [0005](0005-stay-on-spring-boot-3.md) | Stay on Spring Boot 3 and patch dependencies separately |

New records use the same headings: Context, Decision, Consequences, Alternatives.
