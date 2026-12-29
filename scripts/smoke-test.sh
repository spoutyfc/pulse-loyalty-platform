#!/usr/bin/env bash
# Drives one member through the whole platform and checks every hop. Needs curl and jq.
# Usage: docker compose up --build --detach --wait && ./scripts/smoke-test.sh
set -euo pipefail

CORE=${CORE_URL:-http://localhost:8080}
BFF=${BFF_URL:-http://localhost:8082}
PROMO=${PROMO_URL:-http://localhost:8083}
JAEGER=${JAEGER_URL:-http://localhost:16686}
PROMETHEUS=${PROMETHEUS_URL:-http://localhost:9090}
RUN=$(date +%s)-$RANDOM

pass() { printf '  ok    %s\n' "$1"; }
fail() { printf '  FAIL  %s\n        %s\n' "$1" "${2:-}" >&2; exit 1; }

# eventually <description> <command...>: retries for 60 seconds until the command succeeds.
eventually() {
  local description=$1; shift
  for _ in $(seq 60); do
    if "$@" >/dev/null 2>&1; then pass "$description"; return; fi
    sleep 1
  done
  fail "$description" "timed out"
}

expect() { [[ $2 == "$3" ]] && pass "$1" || fail "$1" "expected $3, got $2"; }

post() { # <url> <idempotency key> <body> [extra curl arguments]
  curl --silent --show-error --request POST "$1" \
    --header 'Content-Type: application/json' --header "Idempotency-Key: $2" --data "$3" "${@:4}"
}

graphql() { # <query> <variables>
  jq --null-input --arg query "$1" --argjson variables "$2" '{$query, $variables}' |
    curl --silent --show-error "$BFF/graphql" --header 'Content-Type: application/json' --data @-
}

echo "REST, Oracle and idempotency"
member=$(post "$CORE/api/v1/members" none \
  "{\"email\":\"ada-$RUN@example.com\",\"firstName\":\"Ada\",\"lastName\":\"Lovelace\"}" | jq -r .id)
[[ $member =~ ^[0-9a-f-]{36}$ ]] && pass "member enrolled" || fail "member enrolled" "$member"

trace_id=$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')
purchase="{\"orderId\":\"order-$RUN\",\"channel\":\"MOBILE\",\"currency\":\"USD\",
  \"items\":[{\"sku\":\"COF-ETH-1KG\",\"quantity\":3,\"unitPriceCents\":4000}]}"
receipt=$(post "$CORE/api/v1/members/$member/purchases" "purchase-$RUN" "$purchase" \
  --header "traceparent: 00-$trace_id-00f067aa0ba902b7-01")
expect "purchase of \$120 earns 120 points" "$(jq .points <<<"$receipt")" 120
replay=$(post "$CORE/api/v1/members/$member/purchases" "purchase-$RUN" "$purchase")
expect "retry replays the same receipt" "$(jq -cS . <<<"$replay")" "$(jq -cS . <<<"$receipt")"
status=$(post "$CORE/api/v1/members/$member/redemptions" "overdraft-$RUN" \
  '{"points":9999999,"rewardCode":"GIFT"}' --output /dev/null --write-out '%{http_code}')
expect "overdraft is refused" "$status" 409

echo "Kafka, MongoDB rules and Spanner"
# 120 base + 5 x 120 for coffee + 250 for spending 100 dollars or more
balance_is() {
  curl --silent "$CORE/api/v1/members/$member/balance" |
    jq --exit-status ".pointsBalance == $1 and .source == \"SPANNER\""
}
eventually "promotions add 850 points, visible in Spanner" balance_is 970
awards=$(curl --silent "$PROMO/api/v1/evaluations?orderId=order-$RUN" |
  jq -r '.[0].awards | map(.promotionCode) | join(",")')
expect "MongoDB explains the bonus" "$awards" "COFFEE-5X,SPEND-100"

echo "GraphQL"
view=$(graphql 'query($id: UUID!) { member(id: $id) {
    firstName tier balance { points }
    transactions(first: 5) { items { type points description } }
    activePromotions { code } } }' "{\"id\":\"$member\"}")
expect "one query aggregates both services" \
  "$(jq -r '.data.member | [.firstName, .balance.points, (.transactions.items | length),
     (.activePromotions | length)] | join(" ")' <<<"$view")" "Ada 970 3 2"
redeemed=$(graphql 'mutation($input: RedeemPointsInput!) { redeemPoints(input: $input) {
    points balanceAfter } }' \
  "{\"input\":{\"memberId\":\"$member\",\"idempotencyKey\":\"redeem-$RUN\",\"points\":500,\"rewardCode\":\"GIFT-5\"}}")
expect "mutation redeems points" "$(jq .data.redeemPoints.balanceAfter <<<"$redeemed")" 470
rejected=$(graphql 'mutation($input: RedeemPointsInput!) { redeemPoints(input: $input) { points } }' \
  "{\"input\":{\"memberId\":\"$member\",\"idempotencyKey\":\"redeem2-$RUN\",\"points\":5000,\"rewardCode\":\"GIFT-50\"}}")
expect "errors carry a stable code" \
  "$(jq -r '.errors[0].extensions.code' <<<"$rejected")" INSUFFICIENT_POINTS

echo "RabbitMQ"
post "$CORE/api/v1/members" none \
  "{\"email\":\"$RUN@bounce.example\",\"firstName\":\"Bo\",\"lastName\":\"Unce\"}" >/dev/null
prometheus_has() {
  curl --silent --get "$PROMETHEUS/api/v1/query" --data-urlencode "query=$1" |
    jq --exit-status '.data.result | length > 0'
}
eventually "notifications are delivered" \
  prometheus_has 'notification_delivered_total{template="redemption_confirmed"} > 0'
eventually "a bounced address reaches the dead-letter queue" \
  prometheus_has 'rabbitmq_detailed_queue_messages_ready{queue="notifications.dlq"} > 0'

echo "Tracing and metrics"
trace_services() {
  curl --silent "$JAEGER/api/traces/$trace_id" |
    jq --exit-status '[.data[0].processes[].serviceName] | unique |
      contains(["loyalty-core-service", "notification-worker", "promo-engine-service"])'
}
eventually "one trace spans HTTP, Kafka and RabbitMQ" trace_services
eventually "business metrics are scraped" prometheus_has 'loyalty_points_posted_total{type="bonus"} > 0'
echo "All checks passed (member $member, trace $trace_id)"
