# Spanner degraded, or the balance projection is late

**Impact:** balances are still correct, because reads fall back to Oracle, but each fallback costs up to 200 ms and adds load to Oracle. If only the projection is late, members see an older balance.

## Diagnose

1. Check whether reads fall back, and why:

   ```promql
   sum by (reason) (rate(loyalty_balance_fallback_total[5m]))
   ```

   `unavailable` means that Spanner failed or timed out. `not_projected` is normal for new members.

2. Check whether the projector keeps up:

   ```bash
   docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
     --describe --group loyalty-core.balance-projector
   ```

3. On Google Cloud, check CPU utilisation of the `loyalty` instance and the service status page.

## Fix

| Finding | Action |
| --- | --- |
| Spanner is down | Watch Oracle's load and wait. The projector holds its position and catches up by itself |
| Spanner CPU above 65 % | Raise `spanner_processing_units` in Terraform |
| Lag grows while Spanner is healthy | Add core service instances, up to one consumer per partition (6) |
| `NOT_FOUND` with the local emulator | It keeps its data in memory. Restart the core service to recreate the schema, then rebuild |

## Rebuild the projection

Replaying is safe: rows ignore events that are older than what they hold. Kafka only resets offsets while the group is inactive, so this stops the core service. In production, schedule it.

```bash
docker compose stop loyalty-core-service
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --group loyalty-core.balance-projector --topic loyalty.points.v1 --reset-offsets --to-earliest --execute
docker compose up --detach --wait loyalty-core-service
```

Members whose last event is older than the topic's retention stay on the Oracle fallback until their next transaction.
