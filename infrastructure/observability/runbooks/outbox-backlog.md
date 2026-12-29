# Outbox backlog

**Impact:** purchases and redemptions still succeed. Promotions, balance updates (`transport="kafka"`) or notifications (`transport="rabbitmq"`) are late. Nothing is lost.

## Diagnose

1. See how much is waiting, and since when:

   ```bash
   docker compose exec -T oracle sqlplus -s loyalty/loyalty@//localhost/FREEPDB1 <<'SQL'
   SELECT transport, COUNT(*) AS pending, MIN(created_at) AS oldest
   FROM outbox_message WHERE published_at IS NULL GROUP BY transport;
   SQL
   ```

2. Look for the reason:

   ```bash
   docker compose logs --no-log-prefix --since 10m loyalty-core-service | grep -E 'not accepted|Outbox relay'
   ```

3. Check the broker:

   ```bash
   docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --describe --under-replicated-partitions
   docker compose exec rabbitmq rabbitmq-diagnostics check_local_alarms
   ```

## Fix

| Finding | Action |
| --- | --- |
| Broker down, or a RabbitMQ memory or disk alarm | Restore the broker. The relay retries every 200 ms and drains the backlog in order |
| The same message id is refused again and again | It blocks its transport, because order is preserved. Fix the cause, usually a missing topic or a record that is too large |
| No warnings, but the backlog grows | Another session may hold the lease. Look for a long transaction on `outbox_lease` in `v$lock` |

Never delete a pending row: the ledger already contains the change that it announces.
