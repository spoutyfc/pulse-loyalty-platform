# Runbooks

Every alert links to one of these. Commands are written for the Compose stack; on Kubernetes, use `kubectl exec` in place of `docker compose exec`.

| Alert | Runbook |
| --- | --- |
| `PulseAvailabilityFastBurn`, `PulseAvailabilitySlowBurn`, `PulseLatencyBurn`, `PulseServiceDown` | [slo-burn.md](slo-burn.md) |
| `PulseOutboxBacklog` | [outbox-backlog.md](outbox-backlog.md) |
| `PulseDeadLetters` | [dead-letters.md](dead-letters.md) |
| `PulseBalanceProjectionSlow`, `PulseSpannerFallback` | [spanner-degraded.md](spanner-degraded.md) |
