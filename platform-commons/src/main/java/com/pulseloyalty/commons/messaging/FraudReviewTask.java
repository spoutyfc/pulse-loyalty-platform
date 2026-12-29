package com.pulseloyalty.commons.messaging;

import java.time.Instant;
import java.util.UUID;

/** Asks the fraud team to review a redemption. Does not block the redemption itself. */
public record FraudReviewTask(
    UUID taskId,
    UUID memberId,
    UUID redemptionId,
    long points,
    String reason,
    Instant occurredAt) {}
