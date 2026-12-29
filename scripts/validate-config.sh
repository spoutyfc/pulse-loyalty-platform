#!/usr/bin/env bash
# Checks every configuration file that the Java build does not cover.
# Needs docker, kubectl, kubeconform, oc and terraform.
set -euo pipefail
cd "$(dirname "$0")/.."

CRDS='https://raw.githubusercontent.com/datreeio/CRDs-catalog/main/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json'
OTEL_IMAGE=$(docker compose config --images | grep opentelemetry-collector)
PROMETHEUS_IMAGE=$(docker compose config --images | grep prom/prometheus)

echo "== GKE manifests"
kubectl kustomize infrastructure/k8s/gke |
  kubeconform -strict -summary -schema-location default -schema-location "$CRDS"
kubeconform -strict -summary infrastructure/k8s/gke/secrets.example.yaml

echo "== OpenShift templates"
# kubeconform has no schemas for ImageStream, BuildConfig and Route; "oc process" checks parameters.
for env in infrastructure/openshift/env/*.env; do
  oc process --local --filename infrastructure/openshift/pulse-service-template.yaml \
    --param-file "$env" --output yaml |
    kubeconform -summary -ignore-missing-schemas
done
oc process --local --filename infrastructure/openshift/route-template.yaml \
  --param NAME=loyalty-bff-graphql --param URL_PATH=/graphql --output name

echo "== Prometheus rules"
promtool() {
  docker run --rm --volume "$PWD/infrastructure/observability/prometheus:/rules:ro" --workdir /rules \
    --entrypoint promtool "$PROMETHEUS_IMAGE" "$@"
}
promtool check config prometheus.yml
promtool test rules rules.test.yml

echo "== OpenTelemetry collector"
for config in collector.yaml collector-dynatrace.yaml; do
  docker run --rm --volume "$PWD/infrastructure/observability/otel:/otel:ro" \
    --env DT_ENDPOINT=https://example.live.dynatrace.com/api/v2/otlp --env DT_API_TOKEN=unused \
    "$OTEL_IMAGE" validate --config "/otel/$config"
  echo "$config is valid"
done

echo "== Compose overlay and dashboards"
SPLUNK_GENERAL_TERMS=unused SPLUNK_PASSWORD=unused docker compose \
  --file infrastructure/docker-compose.yml --file infrastructure/docker-compose.splunk.yml config --quiet
python3 -m json.tool infrastructure/observability/grafana/dashboards/pulse-overview.json >/dev/null
python3 -m json.tool infrastructure/observability/dynatrace/dashboard.json >/dev/null

echo "== Terraform"
terraform -chdir=infrastructure/gcp fmt -check -diff
terraform -chdir=infrastructure/gcp init -backend=false -input=false >/dev/null
terraform -chdir=infrastructure/gcp validate
