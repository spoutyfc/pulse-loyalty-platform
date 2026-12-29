package com.pulseloyalty.promo.promotion;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * A promotional rule.
 *
 * @param code stable identifier; also the key that limits payouts to one per order
 * @param priority higher values are considered first
 * @param stackable whether it may combine with other promotions on the same purchase
 */
@Document("promotions")
@CompoundIndex(name = "active_window", def = "{'validFrom': 1, 'validTo': 1}")
public record Promotion(
    @Id String code,
    String name,
    String description,
    Instant validFrom,
    Instant validTo,
    int priority,
    boolean stackable,
    List<Condition> conditions,
    Reward reward) {}
