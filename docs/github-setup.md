# GitHub setup

Settings that live in GitHub rather than in the repository. The commands use the [GitHub CLI](https://cli.github.com) and need admin access.

## Repository details

- **Description:** Retail loyalty platform in Java 21 and Spring Boot 3: an idempotent points ledger, Kafka and RabbitMQ messaging, a GraphQL gateway, and SLO-based observability.
- **Topics:** `java`, `spring-boot`, `graphql`, `kafka`, `rabbitmq`, `oracle-database`, `google-cloud-spanner`, `mongodb`, `kubernetes`, `openshift`, `opentelemetry`, `microservices`

```bash
gh repo edit spoutyfc/pulse-loyalty-platform \
  --description "Retail loyalty platform in Java 21 and Spring Boot 3: an idempotent points ledger, Kafka and RabbitMQ messaging, a GraphQL gateway, and SLO-based observability." \
  --add-topic java,spring-boot,graphql,kafka,rabbitmq,oracle-database,google-cloud-spanner,mongodb,kubernetes,openshift,opentelemetry,microservices \
  --enable-squash-merge --enable-merge-commit=false --enable-rebase-merge=false \
  --delete-branch-on-merge --enable-wiki=false --enable-projects=false
```

## Branch protection for `main`

Run this after the first CI run, so that GitHub knows the check names. Approvals are set to 0 because GitHub does not let authors approve their own pull requests. Once there is a second maintainer, set `required_approving_review_count` to 1 and `require_code_owner_review` to true.

```bash
gh api --method POST repos/spoutyfc/pulse-loyalty-platform/rulesets --input - <<'JSON'
{
  "name": "main",
  "target": "branch",
  "enforcement": "active",
  "conditions": { "ref_name": { "include": ["~DEFAULT_BRANCH"], "exclude": [] } },
  "rules": [
    { "type": "deletion" },
    { "type": "non_fast_forward" },
    { "type": "required_linear_history" },
    { "type": "pull_request", "parameters": {
        "required_approving_review_count": 0,
        "dismiss_stale_reviews_on_push": true,
        "require_code_owner_review": false,
        "require_last_push_approval": false,
        "required_review_thread_resolution": true } },
    { "type": "required_status_checks", "parameters": {
        "strict_required_status_checks_policy": true,
        "required_status_checks": [
          { "context": "Build and test" },
          { "context": "Validate configuration" },
          { "context": "End-to-end smoke test" },
          { "context": "CodeQL" },
          { "context": "Secrets and misconfiguration" },
          { "context": "Dependency review" } ] } }
  ]
}
JSON
```

## Security

Under **Settings > Advanced Security**, turn on the dependency graph first: the Dependency review check fails without it. Then turn on private vulnerability reporting (SECURITY.md links to it), Dependabot alerts, secret scanning and push protection. Leave CodeQL's default setup off, because the workflow replaces it.

## Staging

The deploy job is skipped until these repository variables exist. All values are Terraform outputs:

| Variable | Terraform output |
| --- | --- |
| `GKE_CLUSTER` | `gke_cluster` |
| `GKE_LOCATION` | `gke_location` |
| `GCP_WORKLOAD_IDENTITY_PROVIDER` | `workload_identity_provider` |
| `GCP_DEPLOYER_SERVICE_ACCOUNT` | `deployer_service_account` |

Create an environment named `staging` and restrict it to `main`. The images on GHCR must be public, or the cluster needs a pull secret.

## Profile

1. Create the public repository `mansoorarif/mansoorarif` and copy [`github-profile-README.md`](github-profile-README.md) into it as `README.md`.
2. Pin this repository. GitHub only offers repositories that you own or have contributed to, so either transfer it to `mansoorarif` or make sure that the commits are attributed to that account. After a transfer, replace `spoutyfc` in the README, CODEOWNERS, the Kustomize image names, the alert rules and Terraform.
3. Upload a social preview image under **Settings > General**. `docs/images/grafana-overview.png` works well.

## Checklist

- [ ] Description, topics and merge settings
- [ ] Dependency graph on
- [ ] CI green on `main`, and badges showing it
- [ ] Ruleset active on `main`
- [ ] Private vulnerability reporting and secret scanning
- [ ] Packages on GHCR public and linked to the repository
- [ ] Repository pinned, profile README published
- [ ] Social preview image
