#!/usr/bin/env bash
# Runs Trivy from a digest-pinned image, so that a moved tag cannot change what runs in CI.
# The working directory is mounted at /src. Example: ./scripts/trivy.sh image pulse-loyalty/loyalty-core-service:local
set -euo pipefail

TRIVY_IMAGE=aquasec/trivy@sha256:bcc376de8d77cfe086a917230e818dc9f8528e3c852f7b1aff648949b6258d1c # 0.69.3

exec docker run --rm \
  --volume /var/run/docker.sock:/var/run/docker.sock:ro \
  --volume "$PWD:/src:ro" \
  --volume pulse-trivy-cache:/root/.cache \
  --env TRIVY_IGNOREFILE=/src/.trivyignore.yaml \
  "$TRIVY_IMAGE" "$@"
