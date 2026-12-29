# 0003: REST between services, GraphQL for customer applications

Status: accepted

## Context

The mobile home screen shows profile, balance, recent activity and offers. With REST alone that takes four calls to two services over a mobile network, and each application wants a different subset. Other systems, such as tills and order management, call one operation at a time and rely on HTTP status codes, caching and idempotency.

## Decision

Services expose REST. A separate backend-for-frontend, `loyalty-bff-graphql`, exposes GraphQL to customer applications and calls the REST APIs. It holds no business rules and no data.

## Consequences

- One request loads the home screen. Nested fields load in parallel, and only when selected.
- Nested fields are nullable. If the promotion service is down, the member still sees the balance, and `errors[].extensions.code` says what is missing.
- GraphQL usually answers 200, so availability is measured on the services behind it and on circuit breaker state.
- Query cost needs limits. Depth and complexity are capped.
- One more hop and one more deployment.

## Alternatives

- **GraphQL in every service, with federation.** Pays off with many teams that own parts of the graph. Here it would add a router and a composition step for two services.
- **REST with composite endpoints.** Simple at first, then one endpoint per screen.
