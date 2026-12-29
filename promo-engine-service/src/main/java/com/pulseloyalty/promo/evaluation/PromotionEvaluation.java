package com.pulseloyalty.promo.evaluation;

import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.promo.promotion.PromotionEvaluator.Award;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Event log entry: the purchase as received and what the engine decided. Kept for 90 days. */
@Document("promotion_evaluations")
public record PromotionEvaluation(
    @Id UUID eventId,
    @Indexed String orderId,
    PurchaseRecorded purchase,
    List<String> consideredPromotions,
    List<Award> awards,
    @Indexed(expireAfter = "90d") Instant evaluatedAt) {}
