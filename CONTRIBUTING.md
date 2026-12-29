# Contributing

## Set up

You need JDK 21 and Docker with at least 6 GB of memory. Maven comes with the wrapper.

```bash
./mvnw verify
```

This runs the unit tests (`*Test`) and the integration tests (`*IT`), which start real databases and brokers with Testcontainers. For unit tests only, run `./mvnw test`. To fix formatting, run `./mvnw spotless:apply`.

## Branches

Trunk-based: `main` is always releasable, and every merge to it publishes images and deploys to staging.

1. Branch from `main` as `<type>/<short-description>`, for example `feat/points-expiry`. Aim to merge within two days.
2. Open a pull request. All checks must pass, and a code owner must approve.
3. Squash-merge. The pull request title becomes the commit message, so write it as a conventional commit.

Hide unfinished work behind configuration instead of keeping a branch open.

## Commits

[Conventional Commits](https://www.conventionalcommits.org), in the imperative:

```text
fix(kafka): wait out dependency outages instead of dead-lettering
```

- **Types:** `feat`, `fix`, `perf`, `refactor`, `test`, `docs`, `build`, `ci`, `chore`
- **Scopes:** `core`, `bff`, `promo`, `notifications`, `commons`, `kafka`, `observability`, `infra`, `deps`
- Mark a breaking change with `!` and a `BREAKING CHANGE:` footer.

## Compatibility

Services are deployed one at a time, so old and new versions run side by side.

- **Events:** add optional fields only. Anything else needs a new topic version, such as `loyalty.points.v2`.
- **Database:** add first, remove in a later release. Never edit a Flyway migration that has been merged.
- **GraphQL:** deprecate a field before you remove it.
- **REST:** breaking changes need a new path version.

## Decisions

Add a record to [`docs/adrs`](docs/adrs/README.md) for a new data store, broker, framework or public contract, or anything else that is expensive to reverse.
