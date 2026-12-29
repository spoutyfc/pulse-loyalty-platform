# Dynatrace

The services speak OpenTelemetry, so Dynatrace needs no agent in the application image.

1. Run the collector with [`collector-dynatrace.yaml`](../otel/collector-dynatrace.yaml). It forwards traces, scrapes the Prometheus endpoints and converts counters to the delta temporality that Dynatrace requires.
2. Import the dashboard:

   ```bash
   curl --request POST "https://<environment-id>.live.dynatrace.com/api/config/v1/dashboards" \
     --header "Authorization: Api-Token $DT_API_TOKEN" \
     --header "Content-Type: application/json" \
     --data @dashboard.json
   ```

   The token needs the `WriteConfig` scope.

The collector configuration is checked in CI with `otelcol validate`. The dashboard is a template: it has not been imported into a Dynatrace tenant, so expect to adjust metric keys to the names your environment shows under **Metrics**.
