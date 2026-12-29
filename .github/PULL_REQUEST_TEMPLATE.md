## What and why

<!-- What changes, and which problem it solves. Link the issue: Closes #123 -->

## How it was tested

<!-- Commands you ran, or the tests you added. -->

## Risk and rollout

<!-- What could go wrong, how you would notice, and how to roll back. -->

## Checklist

- [ ] `./mvnw verify` passes
- [ ] Event, REST and GraphQL changes are backward compatible, or versioned
- [ ] Database migrations work with the previous release still running
- [ ] Metrics, alerts and runbooks cover new failure modes
- [ ] An ADR records any decision that is expensive to reverse
