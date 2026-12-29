# Security policy

## Report a vulnerability

Please use [private vulnerability reporting](https://github.com/spoutyfc/pulse-loyalty-platform/security/advisories/new), not a public issue. Include the commit, the steps to reproduce, and the impact you expect. Only the `main` branch receives fixes.

## Before you run this in production

This is a reference project. Two gaps are deliberate:

- **The services do not authenticate callers.** They expect an API gateway in front of them that validates tokens and checks that a caller may act for a member. The GKE ingress is internal for this reason, and the OpenShift routes must not be exposed to the internet without such a gateway.
- **Compose uses default credentials** and plain-text connections. It is for local use only.

## What is in place

| Area | Control |
| --- | --- |
| Pipeline | CodeQL, dependency review, Trivy scans of images, secrets and manifests, Dependabot |
| Images | Run as a non-root user, published with an SBOM and build provenance |
| Kubernetes | Restricted pod security, read-only root file system, default-deny network policies |
| Credentials | Google Secret Manager through External Secrets. Workload Identity for Spanner and for deployments, so there are no key files |
| Data | Bean validation on all input. Email addresses are masked in logs, and Kafka payloads are never logged |
| GraphQL | Limits on query depth and complexity |
| Ledger | Append-only, enforced by an Oracle trigger |

Vulnerabilities that do not apply to this code are listed in [`.trivyignore.yaml`](.trivyignore.yaml), each with a reason and an expiry date.
