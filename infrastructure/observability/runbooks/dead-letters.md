# Dead letters

**Impact:** a notification was not sent, or a fraud review was not opened. RabbitMQ tasks arrive here after three retries over about 2.5 minutes, or at once when a retry cannot help.

## Diagnose

1. See which queue is affected:

   ```bash
   docker compose exec rabbitmq rabbitmqctl list_queues name messages
   ```

2. Read a message without removing it. `x-pulse-error` holds the reason and `x-pulse-attempt` the number of attempts:

   ```bash
   curl --silent --user guest:guest localhost:15672/api/queues/%2F/notifications.dlq/get \
     --header 'Content-Type: application/json' \
     --data '{"count":5,"ackmode":"ack_requeue_true","encoding":"auto"}' |
     jq '.[] | {payload, headers: .properties.headers}'
   ```

3. In Splunk, the saved search **Pulse - Dead-lettered tasks** groups them by error.

## Fix

| Finding | Action |
| --- | --- |
| `PermanentFailureException` | The data is wrong, for example an invalid address. Correct it or discard the message. A replay fails again |
| Provider outage, now over | Replay |
| Bug in the worker | Deploy the fix, then replay |

Replay moves everything that is in the queue now, then removes itself:

```bash
docker compose exec rabbitmq rabbitmqctl set_parameter shovel replay-notifications \
  '{"src-uri":"amqp://","src-queue":"notifications.dlq","src-delete-after":"queue-length","dest-uri":"amqp://","dest-exchange":"pulse.tasks"}'
```

For fraud reviews, use `fraud-review.dlq`. Messages keep their attempt count, so one that has used up its retries returns here on the next failure. The worker skips task ids that it delivered recently, but only per instance and since its last restart, so check for duplicates after a large replay.

## Kafka

Events that fail on their own end up in `<topic>.dlt`, with the exception in the headers. During an outage consumers wait instead.

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic loyalty.points.v1.dlt --from-beginning --timeout-ms 5000 \
  --property print.key=true --property print.headers=true
```
