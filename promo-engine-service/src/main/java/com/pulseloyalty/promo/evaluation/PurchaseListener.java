package com.pulseloyalty.promo.evaluation;

import static net.logstash.logback.argument.StructuredArguments.kv;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulseloyalty.commons.events.BonusAwardRequested;
import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.commons.events.PurchaseRecorded.LineItem;
import com.pulseloyalty.commons.events.Topics;
import com.pulseloyalty.promo.catalog.Product;
import com.pulseloyalty.promo.catalog.ProductRepository;
import com.pulseloyalty.promo.promotion.Promotion;
import com.pulseloyalty.promo.promotion.PromotionEvaluator;
import com.pulseloyalty.promo.promotion.PromotionEvaluator.Award;
import com.pulseloyalty.promo.promotion.PromotionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Evaluates every purchase and requests bonus points for the promotions it qualifies for.
 *
 * <p>Awards are published before the evaluation is saved. If the process dies in between, the
 * purchase is redelivered and the awards are published twice, which the core service absorbs
 * because a promotion pays out once per order. Saving first could lose awards instead.
 */
@Component
class PurchaseListener {

  private static final Logger log = LoggerFactory.getLogger(PurchaseListener.class);

  private final PromotionRepository promotions;
  private final ProductRepository products;
  private final PromotionEvaluationRepository evaluations;
  private final PromotionEvaluator evaluator;
  private final KafkaTemplate<String, String> kafka;
  private final ObjectMapper objectMapper;
  private final MeterRegistry meters;
  private final Clock clock;

  PurchaseListener(
      PromotionRepository promotions,
      ProductRepository products,
      PromotionEvaluationRepository evaluations,
      PromotionEvaluator evaluator,
      KafkaTemplate<String, String> kafka,
      ObjectMapper objectMapper,
      MeterRegistry meters,
      Clock clock) {
    this.promotions = promotions;
    this.products = products;
    this.evaluations = evaluations;
    this.evaluator = evaluator;
    this.kafka = kafka;
    this.objectMapper = objectMapper;
    this.meters = meters;
    this.clock = clock;
  }

  @KafkaListener(topics = Topics.PURCHASES, groupId = "promo-engine.purchases")
  void onPurchaseRecorded(PurchaseRecorded purchase) throws JsonProcessingException {
    if (evaluations.existsById(purchase.eventId())) {
      log.info("Purchase already evaluated", kv("eventId", purchase.eventId()));
      return;
    }
    List<Promotion> candidates = promotions.findActiveAt(purchase.occurredAt());
    List<Award> awards = evaluator.evaluate(purchase, candidates, categoriesOf(purchase));
    publish(purchase, awards);
    evaluations.save(
        new PromotionEvaluation(
            purchase.eventId(),
            purchase.orderId(),
            purchase,
            candidates.stream().map(Promotion::code).toList(),
            awards,
            clock.instant()));
    meters
        .counter("promo.evaluations", "outcome", awards.isEmpty() ? "no_match" : "awarded")
        .increment();
    log.info(
        "Purchase evaluated",
        kv("orderId", purchase.orderId()),
        kv("memberId", purchase.memberId()),
        kv("candidates", candidates.size()),
        kv("bonusPoints", awards.stream().mapToLong(Award::points).sum()));
  }

  private Map<String, String> categoriesOf(PurchaseRecorded purchase) {
    var skus = purchase.items().stream().map(LineItem::sku).collect(Collectors.toSet());
    return products.findAllById(skus).stream()
        .collect(Collectors.toMap(Product::sku, Product::category));
  }

  /** Waits for the broker, so that a failed send fails the listener and Kafka redelivers. */
  private void publish(PurchaseRecorded purchase, List<Award> awards)
      throws JsonProcessingException {
    var sends = new CompletableFuture<?>[awards.size()];
    for (int i = 0; i < sends.length; i++) {
      Award award = awards.get(i);
      var request =
          new BonusAwardRequested(
              UUID.randomUUID(),
              purchase.memberId(),
              purchase.orderId(),
              award.promotionCode(),
              award.promotionName(),
              award.points(),
              clock.instant());
      sends[i] =
          kafka.send(
              Topics.BONUS_AWARDS,
              purchase.memberId().toString(),
              objectMapper.writeValueAsString(request));
    }
    CompletableFuture.allOf(sends).join();
  }
}
