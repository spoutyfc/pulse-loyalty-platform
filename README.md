# PulseLoyalty

[![CI](https://github.com/spoutyfc/pulse-loyalty-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/spoutyfc/pulse-loyalty-platform/actions/workflows/ci.yml)
[![Security](https://github.com/spoutyfc/pulse-loyalty-platform/actions/workflows/security.yml/badge.svg)](https://github.com/spoutyfc/pulse-loyalty-platform/actions/workflows/security.yml)
[![Java 21](https://img.shields.io/badge/Java-21-437291)](pom.xml)
[![Spring Boot 3.5](https://img.shields.io/badge/Spring_Boot-3.5-6DB33F)](pom.xml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

A retail loyalty platform: members earn points on purchases, promotions add bonuses, and members redeem points for rewards. It is built around the hard part of that problem, which is keeping a points ledger correct through retries, concurrent requests and outages.

[Architecture](#architecture) · [Traceability matrix](#resume-to-code-traceability-matrix) · [Quick start](#quick-start) · [Decisions](docs/adrs/README.md) · [Runbooks](infrastructure/observability/runbooks/README.md) · [Limits](#limits)

## Architecture

```mermaid
flowchart LR
  app([Mobile and web apps]) -->|GraphQL| bff[loyalty-bff-graphql]
  pos([Tills and order systems]) -->|REST| core[loyalty-core-service]
  bff -->|REST| core
  bff -->|REST| promo[promo-engine-service]

  core -->|"ledger + outbox, one transaction"| oracle[(Oracle)]
  core <-->|balance reads| spanner[(Cloud Spanner)]
  promo -->|rules, evaluations| mongo[(MongoDB)]

  core <-->|purchases, points, bonus awards| kafka{{Kafka}}
  kafka <-->|purchases, bonus awards| promo
  core -->|notifications, fraud reviews| rabbit{{RabbitMQ}}
  rabbit --> worker[notification-worker]
```

What happens on a purchase:

1. The core service locks the member's account in Oracle, then writes the ledger entry, the idempotency record and the outgoing messages in one transaction.
2. The outbox relay publishes the messages. Kafka carries events that several consumers read; RabbitMQ carries tasks that one worker does.
3. The promotion engine evaluates its MongoDB rules and requests bonus points, which the core service posts once per order and promotion.
4. A consumer copies the new balance to Spanner. Balance reads go there, and fall back to Oracle if Spanner is slow.

Under test, this holds up as follows:

| Situation | Behaviour | Checked by |
| --- | --- | --- |
| A client retries a purchase | Same receipt, points posted once | `LoyaltyCoreIT.retryWithTheSameKeyReplaysTheFirstResponse` |
| Concurrent redemptions | The balance never goes below zero | `LoyaltyCoreIT.concurrentRedemptionsCannotOverdraw` |
| Kafka and RabbitMQ are down | Purchases succeed, and the outbox drains afterwards | Manual drill on the Compose stack |
| Spanner is down | Reads answer from Oracle, and the projection catches up | `LoyaltyCoreIT.projectionCatchesUpAfterASpannerOutage` |
| The promotion service is down | GraphQL returns the balance and an error for the missing field | `MemberGraphQlControllerTest.aFailingServiceCostsOneFieldNotTheResponse` |

### Repository

```text
├── loyalty-core-service/      Points ledger, REST API, outbox (Oracle, Spanner)
├── loyalty-bff-graphql/       GraphQL gateway for customer applications
├── promo-engine-service/      Promotion rules and product catalog (MongoDB, Kafka)
├── notification-worker/       Notifications and fraud reviews (RabbitMQ)
├── platform-commons/          Event contracts, Kafka conventions, Splunk appender
├── infrastructure/
│   ├── docker-compose.yml     The whole platform on one machine
│   ├── k8s/gke/               Kustomize manifests for GKE
│   ├── openshift/             Build, deployment and route templates
│   ├── gcp/                   Terraform: GKE, Spanner, Secret Manager, Workload Identity
│   └── observability/         Prometheus, Grafana, OpenTelemetry, Splunk, Dynatrace, runbooks
├── docs/adrs/                 Architecture decision records
├── scripts/                   Smoke test and configuration checks
└── .github/                   Workflows, templates, CODEOWNERS, Dependabot
```

## Resume-to-Code Traceability Matrix

Each row names code to read and a command that proves it. `curl` commands need the [running stack](#quick-start); `./mvnw` commands need only Java 21 and Docker.

### Languages and APIs

| Resume Skill / Technology | Where It Lives (Exact File/Folder Path) | How It Is Used (Concrete Implementation Detail) | Proof / Test / Demo Command |
| --- | --- | --- | --- |
| Java 21 | [`Condition.java`](promo-engine-service/src/main/java/com/pulseloyalty/promo/promotion/Condition.java), [`PromotionEvaluator.java`](promo-engine-service/src/main/java/com/pulseloyalty/promo/promotion/PromotionEvaluator.java) | Sealed interfaces and records model promotion rules, matched with exhaustive `switch` patterns. Requests run on virtual threads | `./mvnw test -pl promo-engine-service -am` |
| Spring Boot 3 | [`pom.xml`](pom.xml), [`pulse-defaults.yml`](platform-commons/src/main/resources/pulse-defaults.yml) | Four services share one set of operational defaults: graceful shutdown, probes, metrics and tracing | `curl localhost:8080/readyz` |
| REST | [`TransactionController.java`](loyalty-core-service/src/main/java/com/pulseloyalty/core/api/TransactionController.java), [`ApiExceptionHandler.java`](loyalty-core-service/src/main/java/com/pulseloyalty/core/api/ApiExceptionHandler.java) | Required `Idempotency-Key`, RFC 9457 problem responses with stable codes, keyset pagination, OpenAPI | `./mvnw test -pl loyalty-core-service -am` or open [Swagger UI](http://localhost:8080/swagger-ui.html) |
| GraphQL | [`schema.graphqls`](loyalty-bff-graphql/src/main/resources/graphql/schema.graphqls), [`MemberGraphQlController.java`](loyalty-bff-graphql/src/main/java/com/pulseloyalty/bff/graphql/MemberGraphQlController.java) | Parallel field resolvers over two services, partial results, depth and complexity limits, circuit breakers | `./mvnw test -pl loyalty-bff-graphql -am` or open [GraphiQL](http://localhost:8082/graphiql) |

### Data

| Resume Skill / Technology | Where It Lives (Exact File/Folder Path) | How It Is Used (Concrete Implementation Detail) | Proof / Test / Demo Command |
| --- | --- | --- | --- |
| Oracle | [`V1__loyalty_schema.sql`](loyalty-core-service/src/main/resources/db/migration/V1__loyalty_schema.sql), [`TransactionService.java`](loyalty-core-service/src/main/java/com/pulseloyalty/core/transaction/TransactionService.java) | System of record. Row locks per member, an append-only ledger enforced by a PL/SQL trigger, a function-based index, `SKIP LOCKED` leases | `./mvnw verify -pl loyalty-core-service -am` |
| Cloud Spanner | [`SpannerBalanceStore.java`](loyalty-core-service/src/main/java/com/pulseloyalty/core/balance/SpannerBalanceStore.java), [`schema.sql`](loyalty-core-service/src/main/resources/spanner/schema.sql) | Versioned balance projection, written in read-write transactions and read with a 200 ms deadline. Runs on the emulator locally | `curl localhost:8080/api/v1/members/$MEMBER/balance` returns `"source":"SPANNER"` |
| MongoDB | [`Promotion.java`](promo-engine-service/src/main/java/com/pulseloyalty/promo/promotion/Promotion.java), [`PromotionEvaluation.java`](promo-engine-service/src/main/java/com/pulseloyalty/promo/evaluation/PromotionEvaluation.java) | Polymorphic rule documents, and an evaluation log that expires after 90 days through a TTL index | `./mvnw verify -pl promo-engine-service -am` |

### Messaging

| Resume Skill / Technology | Where It Lives (Exact File/Folder Path) | How It Is Used (Concrete Implementation Detail) | Proof / Test / Demo Command |
| --- | --- | --- | --- |
| Kafka | [`KafkaPlatformConfiguration.java`](platform-commons/src/main/java/com/pulseloyalty/commons/kafka/KafkaPlatformConfiguration.java), [`OutboxRelay.java`](loyalty-core-service/src/main/java/com/pulseloyalty/core/outbox/OutboxRelay.java) | Events keyed by member, published through a transactional outbox. Consumers wait out dependency outages and send only bad records to `.dlt` topics | `./mvnw verify -pl loyalty-core-service -am` |
| RabbitMQ with dead-letter exchanges | [`QueueTopology.java`](notification-worker/src/main/java/com/pulseloyalty/notification/messaging/QueueTopology.java), [`FailureRouter.java`](notification-worker/src/main/java/com/pulseloyalty/notification/messaging/FailureRouter.java) | Quorum queues, retry queues of 5 s, 30 s and 2 min that dead-letter back to the work queue, a final `.dlq`, publisher confirms | `./mvnw verify -pl notification-worker -am` |

### Cloud and containers

| Resume Skill / Technology | Where It Lives (Exact File/Folder Path) | How It Is Used (Concrete Implementation Detail) | Proof / Test / Demo Command |
| --- | --- | --- | --- |
| Docker | [`Dockerfile`](loyalty-core-service/Dockerfile), [`docker-compose.yml`](infrastructure/docker-compose.yml) | Multi-stage, layered, non-root images. Compose starts four services and nine backing containers in health order | `docker compose up --build --detach --wait` |
| Kubernetes on GKE | [`infrastructure/k8s/gke`](infrastructure/k8s/gke) | Kustomize: autoscaling, disruption budgets, zone spreading, restricted pod security, default-deny network policies, internal load balancer | `kubectl kustomize infrastructure/k8s/gke` |
| OpenShift | [`pulse-service-template.yaml`](infrastructure/openshift/pulse-service-template.yaml), [`route-template.yaml`](infrastructure/openshift/route-template.yaml) | One template per concern: BuildConfig and ImageStream, Deployment, edge-terminated Route. Images run under any user id | `oc process --local -f infrastructure/openshift/route-template.yaml -p NAME=loyalty-bff-graphql -p URL_PATH=/graphql` |
| Google Cloud | [`infrastructure/gcp`](infrastructure/gcp), [`external-secrets.yaml`](infrastructure/k8s/gke/external-secrets.yaml) | Terraform for GKE Autopilot, Spanner, Secret Manager and keyless deployment through Workload Identity Federation | `cd infrastructure/gcp && terraform init -backend=false && terraform validate` |

### Observability

| Resume Skill / Technology | Where It Lives (Exact File/Folder Path) | How It Is Used (Concrete Implementation Detail) | Proof / Test / Demo Command |
| --- | --- | --- | --- |
| OpenTelemetry, distributed tracing | [`TraceContext.java`](loyalty-core-service/src/main/java/com/pulseloyalty/core/outbox/TraceContext.java), [`collector.yaml`](infrastructure/observability/otel/collector.yaml) | One trace spans HTTP, the outbox, Kafka and RabbitMQ, because the outbox stores the W3C `traceparent` | `./scripts/smoke-test.sh`, then open [Jaeger](http://localhost:16686) |
| Splunk | [`SplunkHecAppender.java`](platform-commons/src/main/java/com/pulseloyalty/commons/logging/SplunkHecAppender.java), [`savedsearches.conf`](infrastructure/observability/splunk/app/default/savedsearches.conf) | JSON logs with trace ids, a batching HTTP Event Collector appender that never blocks requests, SPL alerts and a dashboard | `./mvnw test -pl platform-commons` |
| Dynatrace | [`collector-dynatrace.yaml`](infrastructure/observability/otel/collector-dynatrace.yaml), [`dashboard.json`](infrastructure/observability/dynatrace/dashboard.json) | OTLP export of traces and metrics, with the delta temporality that Dynatrace requires | `./scripts/validate-config.sh` |
| Prometheus, Grafana | [`prometheus.yml`](infrastructure/observability/prometheus/prometheus.yml), [`pulse-overview.json`](infrastructure/observability/grafana/dashboards/pulse-overview.json) | Technical and business metrics on a provisioned dashboard | Open [Grafana](http://localhost:3000/d/pulse-overview) |
| Custom SLOs | [`slo.yml`](infrastructure/observability/prometheus/rules/slo.yml), [`rules.test.yml`](infrastructure/observability/prometheus/rules.test.yml) | 99.9 % availability and 99 % of requests under 300 ms, with multi-window burn-rate alerts. The alerts have unit tests, and each links to a [runbook](infrastructure/observability/runbooks/README.md) | `./scripts/validate-config.sh` |
| Health, readiness and liveness probes | [`application.yml`](loyalty-core-service/src/main/resources/application.yml), [`deployment-defaults.patch.yaml`](infrastructure/k8s/gke/deployment-defaults.patch.yaml) | Startup, readiness and liveness probes. Readiness depends only on Oracle, so an outage of Spanner or a broker does not take pods out of rotation | `curl localhost:8080/livez; curl localhost:8080/readyz` |

### Delivery and quality

| Resume Skill / Technology | Where It Lives (Exact File/Folder Path) | How It Is Used (Concrete Implementation Detail) | Proof / Test / Demo Command |
| --- | --- | --- | --- |
| GitHub Actions: build and tests | [`ci.yml`](.github/workflows/ci.yml) | Formatting, unit and integration tests, configuration checks, and an end-to-end test on the full Compose stack | [CI runs](https://github.com/spoutyfc/pulse-loyalty-platform/actions/workflows/ci.yml) |
| GitHub Actions: security scanning | [`security.yml`](.github/workflows/security.yml), [`trivy.sh`](scripts/trivy.sh) | CodeQL, dependency review, and Trivy for secrets, manifests and images | [Security runs](https://github.com/spoutyfc/pulse-loyalty-platform/actions/workflows/security.yml) |
| GitHub Actions: images and staging | [`release.yml`](.github/workflows/release.yml) | Scans, then publishes to GHCR with SBOM and provenance. Deploys to GKE without stored keys, and rolls back if the rollout fails | [Release runs](https://github.com/spoutyfc/pulse-loyalty-platform/actions/workflows/release.yml) |
| Branching strategy | [`CONTRIBUTING.md`](CONTRIBUTING.md) | Trunk-based, squash merges, Conventional Commits, rules for backward-compatible changes | `git log --oneline` |
| Pull request and issue templates, CODEOWNERS, Dependabot | [`PULL_REQUEST_TEMPLATE.md`](.github/PULL_REQUEST_TEMPLATE.md), [`ISSUE_TEMPLATE`](.github/ISSUE_TEMPLATE), [`CODEOWNERS`](.github/CODEOWNERS), [`dependabot.yml`](.github/dependabot.yml) | Prompts for risk and rollback, issue forms, grouped weekly updates | Open a [new issue](https://github.com/spoutyfc/pulse-loyalty-platform/issues/new/choose) |
| Architecture decision records | [`docs/adrs`](docs/adrs/README.md) | Five decisions with their costs and rejected alternatives | Read [Kafka and RabbitMQ](docs/adrs/0001-kafka-for-events-rabbitmq-for-tasks.md) |
| JUnit 5, Mockito | [`TransactionServiceTest.java`](loyalty-core-service/src/test/java/com/pulseloyalty/core/transaction/TransactionServiceTest.java), [`FailureRouterTest.java`](notification-worker/src/test/java/com/pulseloyalty/notification/messaging/FailureRouterTest.java) | 76 unit and slice tests, including parameterised tier boundaries and broker failures | `./mvnw test` |
| Testcontainers | [`LoyaltyCoreIT.java`](loyalty-core-service/src/test/java/com/pulseloyalty/core/LoyaltyCoreIT.java), [`NotificationWorkerIT.java`](notification-worker/src/test/java/com/pulseloyalty/notification/NotificationWorkerIT.java) | 20 integration tests against real Oracle, Spanner emulator, MongoDB, Kafka and RabbitMQ | `./mvnw verify` |

## Quick start

You need Docker with Compose 2.20 or later and 6 GB of free memory. The first build downloads images and dependencies.

```bash
docker compose up --build --detach --wait
```

Check every hop, from REST to the dead-letter queue. This needs `curl` and `jq`:

```bash
./scripts/smoke-test.sh
```

### REST

Enrol a member:

```bash
MEMBER=$(curl --silent localhost:8080/api/v1/members \
  --header 'Content-Type: application/json' \
  --data '{"email":"ada@example.com","firstName":"Ada","lastName":"Lovelace"}' | jq -r .id)
```

Record a purchase. Send it twice: the second response is `200` with `Idempotency-Replayed: true`, and no points are added.

```bash
curl --include localhost:8080/api/v1/members/$MEMBER/purchases \
  --header 'Content-Type: application/json' \
  --header 'Idempotency-Key: demo-1' \
  --data '{"orderId":"A-1001","channel":"MOBILE","currency":"USD",
           "items":[{"sku":"COF-ETH-1KG","quantity":3,"unitPriceCents":4000}]}'
```

The purchase earns 120 points. A moment later, two promotions add 850:

```bash
curl --silent localhost:8080/api/v1/members/$MEMBER/balance
```

```json
{"memberId":"d3347b4e-d972-4674-b0cd-24232d7a711e","tier":"BRONZE","pointsBalance":970,"lifetimePoints":970,"ledgerVersion":3,"asOf":"2026-12-29T01:58:34.625346Z","source":"SPANNER"}
```

### GraphQL

Run this in [GraphiQL](http://localhost:8082/graphiql), with the member id as `$id`:

```graphql
query Home($id: UUID!) {
  member(id: $id) {
    firstName
    tier
    balance { points }
    transactions(first: 3) { items { type points description } }
    activePromotions { code name }
  }
}
```

Or from the shell:

```bash
curl --silent localhost:8082/graphql --header 'Content-Type: application/json' \
  --data '{"query":"{ member(id: \"'$MEMBER'\") { firstName balance { points } activePromotions { code } } }"}'
```

```json
{"data":{"member":{"firstName":"Ada","balance":{"points":970},"activePromotions":[{"code":"COFFEE-5X"},{"code":"SPEND-100"}]}}}
```

### Consoles

| | Address |
| --- | --- |
| Swagger UI | [core](http://localhost:8080/swagger-ui.html), [promotions](http://localhost:8083/swagger-ui.html) |
| GraphiQL | <http://localhost:8082/graphiql> |
| Grafana | <http://localhost:3000/d/pulse-overview> |
| Jaeger | <http://localhost:16686> |
| Prometheus | <http://localhost:9090/alerts> |
| RabbitMQ | <http://localhost:15672> (guest / guest) |

### Tests

| Command | Runs |
| --- | --- |
| `./mvnw test` | Unit and slice tests |
| `./mvnw verify` | Those plus the Testcontainers integration tests |
| `./scripts/smoke-test.sh` | End to end, on the running stack |
| `./scripts/validate-config.sh` | Kubernetes, OpenShift, Terraform, Prometheus and collector configuration |

To stop the platform and delete its data, run `docker compose down --volumes`.

## What it looks like running

Captured from the Compose stack with a load generator at about 110 requests per second on the core service, on a 4-core machine. This shows the dashboard at work; it is not a benchmark.

![Grafana dashboard with SLOs, traffic, latency and business metrics](docs/images/grafana-overview.png)

One purchase in Jaeger, followed from HTTP through the outbox, Kafka, the promotion engine and RabbitMQ:

![Jaeger trace of a purchase with 23 spans across three services](docs/images/jaeger-trace.png)

**Logs** are JSON, and share a trace id across services. Two lines from that trace:

```json
{"@timestamp":"2026-12-29T01:58:34.396840241Z","message":"Purchase evaluated","logger_name":"com.pulseloyalty.promo.evaluation.PurchaseListener","thread_name":"kafka-1","level":"INFO","service":"promo-engine-service","traceId":"53feed9a2c69ed0eb97f1e1a7cae3128","spanId":"ed1c5749ad8f9cf8","orderId":"A-1001","memberId":"d3347b4e-d972-4674-b0cd-24232d7a711e","candidates":3,"bonusPoints":850}
{"@timestamp":"2026-12-29T01:58:34.440076582Z","message":"Ledger entry posted","logger_name":"com.pulseloyalty.core.transaction.TransactionService","thread_name":"kafka-2","level":"INFO","service":"loyalty-core-service","traceId":"53feed9a2c69ed0eb97f1e1a7cae3128","spanId":"24cd868dc37b1c37","memberId":"d3347b4e-d972-4674-b0cd-24232d7a711e","entryType":"BONUS","points":250,"balanceAfter":970,"ledgerVersion":3}
```

**Splunk** alert on members who redeem unusually often ([all searches](infrastructure/observability/splunk/app/default/savedsearches.conf)):

```spl
index=pulse message="Ledger entry posted" entryType=BURN
| bin _time span=10m
| stats count AS redemptions, sum(eval(-points)) AS points BY _time, memberId
| where redemptions >= 5
| sort - redemptions
```

**Metrics** from `/actuator/prometheus`, on the management port:

```text
loyalty_points_posted_total{application="loyalty-core-service",type="bonus"} 2699090.0
loyalty_points_posted_total{application="loyalty-core-service",type="earn"} 1342928.0
loyalty_outbox_pending{application="loyalty-core-service",transport="kafka"} 15.0
loyalty_balance_fallback_total{application="loyalty-core-service",reason="not_projected"} 508.0
notification_failures_total{action="dead_lettered",application="notification-worker",queue="notifications"} 1.0
```

## Limits

- **No caller authentication.** The services expect an API gateway in front of them. See [SECURITY.md](SECURITY.md).
- **Notifications are simulated.** The worker logs a message instead of calling an email or SMS provider.
- **Checked, but not deployed.** GKE, OpenShift and Terraform configuration passes schema and syntax checks in CI. It has not run on a live cluster or project.
- **Not tried against live accounts.** The Splunk appender is tested against a stub collector, and the Dynatrace collector configuration is validated, but neither has sent data to a real tenant.
- **Points do not expire,** and there is no refund flow.
- **Spring Boot 3.5 no longer gets free fixes.** [ADR 0005](docs/adrs/0005-stay-on-spring-boot-3.md) explains how that is handled.

## License

[MIT](LICENSE)
