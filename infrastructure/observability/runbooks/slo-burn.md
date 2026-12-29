# Error budget burn, or a service is down

**Impact:** customers see errors or slow responses. At the fast-burn rate, the monthly budget is gone in about two days.

## Diagnose

1. Find the failing endpoint:

   ```promql
   sum by (application, uri, status) (rate(http_server_requests_seconds_count{outcome="SERVER_ERROR"}[5m]))
   ```

2. Check what the service depends on:

   ```bash
   curl --silent localhost:8080/readyz | jq
   ```

   `loyalty-core-service` is not ready without Oracle. Kafka, RabbitMQ and Spanner do not affect readiness.

3. Read the errors. In Splunk:

   ```spl
   index=pulse level=ERROR service="loyalty-core-service" | stats count, latest(traceId) BY logger_name, message
   ```

   With Compose:

   ```bash
   docker compose logs --no-log-prefix --since 10m loyalty-core-service | grep '"level":"ERROR"'
   ```

4. Open one of the trace ids in Jaeger, or in Dynatrace, to see which hop is slow.

## Fix

| Finding | Action |
| --- | --- |
| Started with a deployment | Roll back: `kubectl --namespace pulse-loyalty rollout undo deployment/<service>` |
| Oracle unreachable | Escalate to the database team. Pods recover by themselves |
| `hikaricp_connections_pending` stays above 0 | Look for a blocking session or slow SQL before you raise `ORACLE_POOL_SIZE` |
| Only the BFF is affected, `resilience4j_circuitbreaker_state{state="open"} == 1` | Fix the service behind it. The breaker closes by itself |
| Latency grows with traffic | Check that the HorizontalPodAutoscaler is not at its maximum |

## Close

The alert clears when the short window is healthy again. If more than 20 % of the monthly budget was spent, write a post-incident review.
