# 0002: One data store per access pattern

Status: accepted

## Context

Points are a liability, so the ledger needs strict transactions and an audit trail. Balances are read far more often than they change, from every channel. Promotion rules change shape with each campaign.

## Decision

| Store | Holds | Why this store |
| --- | --- | --- |
| **Oracle** | Members, accounts, ledger, idempotency records, outbox | System of record. Row locks serialise writes per member; constraints and a trigger enforce the rules even against faulty code |
| **Cloud Spanner** | One balance row per member | Strongly consistent reads that scale horizontally and across regions, without adding load to Oracle |
| **MongoDB** | Products, promotion rules, evaluation log | Rules are nested documents that differ by type, and evaluations expire through a TTL index |

Only Oracle is authoritative. Spanner is a projection built from `loyalty.points.v1`, and each row stores the ledger version it reflects. An event with an older version is ignored, so replays and duplicates are harmless.

## Consequences

- A balance read may trail the ledger. Responses include `ledgerVersion` and `source`, so that a client can compare them with its receipt.
- Redemptions never trust Spanner. They check the balance in Oracle, under the row lock.
- When Spanner is slow or down, reads fall back to Oracle after 200 ms. During recovery a balance can briefly step back to an older version, until the projection has caught up.
- If the projection is lost, it is [rebuilt from Kafka](../../infrastructure/observability/runbooks/spanner-degraded.md#rebuild-the-projection), as far back as the topic's retention allows.

## Alternatives

- **Oracle only.** The right choice at moderate load. The projection pays off when reads outgrow a read replica or need to be close to customers in several regions.
- **Spanner only.** Removes the projection, but moves the ledger off the database that finance and audit already rely on.
- **Redis for balances.** Faster, but adds invalidation problems and weaker durability.
