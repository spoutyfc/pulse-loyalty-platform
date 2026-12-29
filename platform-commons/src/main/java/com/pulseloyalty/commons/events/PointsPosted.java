package com.pulseloyalty.commons.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Published to {@link Topics#POINTS} for every ledger entry. {@code ledgerVersion} increases by one
 * per entry per member, so consumers can discard duplicates and out-of-order deliveries.
 */
public record PointsPosted(
    UUID eventId,
    UUID memberId,
    long ledgerVersion,
    String entryType,
    long points,
    long balanceAfter,
    long lifetimePoints,
    String tier,
    String sourceRef,
    Instant occurredAt) {}
