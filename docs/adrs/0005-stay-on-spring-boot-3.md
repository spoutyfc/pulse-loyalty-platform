# 0005: Stay on Spring Boot 3 and patch dependencies separately

Status: accepted

## Context

The platform targets Java 21 and Spring Boot 3. Free support for the 3.5 line has ended, so some security fixes appear only in Spring Framework 7, which needs Spring Boot 4.

## Decision

Stay on Spring Boot 3.5 for now, under three conditions:

1. Libraries that Spring Boot manages but does not own (Tomcat, Jackson, Netty, the RabbitMQ client) are raised to patched versions in [`pom.xml`](../../pom.xml). The integration tests run against those versions.
2. The release workflow blocks images that have a fixable critical vulnerability.
3. A finding that cannot be fixed on this line is accepted only in [`.trivyignore.yaml`](../../.trivyignore.yaml), with the reason why it does not apply and an expiry date.

## Consequences

- Overrides leave the combination that Spring tests, so our own tests carry more weight.
- When an exception expires, the release stops until someone reassesses it.
- Move to Spring Boot 4 as soon as a finding does apply to code that we run. Jackson 3 and the split auto-configuration modules make up most of that work.

## Alternatives

- **Spring Boot 4 now.** The better long-term choice. Deferred, because Spring Boot 3 is a requirement of this project.
- **Commercial support for 3.5.** Provides the fixes without a migration, for a licence fee.
