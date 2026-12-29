package com.pulseloyalty.promo.promotion;

import static org.assertj.core.api.Assertions.assertThat;

import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.commons.events.PurchaseRecorded.LineItem;
import com.pulseloyalty.promo.promotion.Condition.CategoryIn;
import com.pulseloyalty.promo.promotion.Condition.ChannelIn;
import com.pulseloyalty.promo.promotion.Condition.MinimumSpend;
import com.pulseloyalty.promo.promotion.Condition.TierIn;
import com.pulseloyalty.promo.promotion.PromotionEvaluator.Award;
import com.pulseloyalty.promo.promotion.Reward.FlatPoints;
import com.pulseloyalty.promo.promotion.Reward.PointsPerDollar;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PromotionEvaluatorTest {

  private static final Map<String, String> CATALOG =
      Map.of("COFFEE", "coffee", "HOODIE", "apparel");

  private final PromotionEvaluator evaluator = new PromotionEvaluator();

  @Test
  void rewardsOnlySpendInTheMatchingCategory() {
    var purchase = purchase("GOLD", "WEB", item("COFFEE", 2, 1_550), item("HOODIE", 1, 6_000));
    var promotion = stackable("C", new PointsPerDollar(5, 1_000), new CategoryIn(Set.of("coffee")));

    assertThat(evaluator.evaluate(purchase, List.of(promotion), CATALOG))
        .containsExactly(new Award("C", "C", 155));
  }

  @Test
  void minimumSpendCountsEligibleItemsOnly() {
    var purchase = purchase("GOLD", "WEB", item("COFFEE", 1, 2_000), item("HOODIE", 1, 9_000));
    var promotion =
        stackable(
            "C", new FlatPoints(50), new MinimumSpend(5_000), new CategoryIn(Set.of("coffee")));

    assertThat(evaluator.evaluate(purchase, List.of(promotion), CATALOG)).isEmpty();
  }

  @Test
  void perDollarRewardIsCapped() {
    var purchase = purchase("GOLD", "WEB", item("COFFEE", 1, 100_000));

    assertThat(
            evaluator.evaluate(
                purchase, List.of(stackable("C", new PointsPerDollar(5, 1_000))), CATALOG))
        .containsExactly(new Award("C", "C", 1_000));
  }

  @Test
  void allConditionsMustHold() {
    var promotion =
        stackable(
            "P", new FlatPoints(100), new TierIn(Set.of("GOLD")), new ChannelIn(Set.of("MOBILE")));

    assertThat(
            evaluator.evaluate(
                purchase("GOLD", "MOBILE", item("X", 1, 100)), List.of(promotion), CATALOG))
        .hasSize(1);
    assertThat(
            evaluator.evaluate(
                purchase("GOLD", "WEB", item("X", 1, 100)), List.of(promotion), CATALOG))
        .isEmpty();
    assertThat(
            evaluator.evaluate(
                purchase("BRONZE", "MOBILE", item("X", 1, 100)), List.of(promotion), CATALOG))
        .isEmpty();
  }

  @Test
  void stackablePromotionsCombine() {
    var purchase = purchase("GOLD", "WEB", item("COFFEE", 1, 100));

    assertThat(
            evaluator.evaluate(
                purchase,
                List.of(stackable("A", new FlatPoints(10)), stackable("B", new FlatPoints(20))),
                CATALOG))
        .extracting(Award::promotionCode)
        .containsExactly("A", "B");
  }

  @Test
  void anExclusivePromotionSuppressesLowerPriorities() {
    var purchase = purchase("GOLD", "WEB", item("COFFEE", 1, 100));

    assertThat(
            evaluator.evaluate(
                purchase,
                List.of(exclusive("A", new FlatPoints(10)), stackable("B", new FlatPoints(20))),
                CATALOG))
        .extracting(Award::promotionCode)
        .containsExactly("A");
  }

  @Test
  void anExclusivePromotionLosesToAHigherPriorityMatch() {
    var purchase = purchase("GOLD", "WEB", item("COFFEE", 1, 100));

    assertThat(
            evaluator.evaluate(
                purchase,
                List.of(
                    stackable("A", new FlatPoints(10)),
                    exclusive("B", new FlatPoints(500)),
                    stackable("C", new FlatPoints(20))),
                CATALOG))
        .extracting(Award::promotionCode)
        .containsExactly("A", "C");
  }

  @Test
  void unknownProductsMatchNoCategory() {
    var purchase = purchase("GOLD", "WEB", item("UNKNOWN", 1, 5_000));
    var promotion = stackable("C", new FlatPoints(10), new CategoryIn(Set.of("coffee")));

    assertThat(evaluator.evaluate(purchase, List.of(promotion), CATALOG)).isEmpty();
  }

  private static Promotion stackable(String code, Reward reward, Condition... conditions) {
    return promotion(code, true, reward, conditions);
  }

  private static Promotion exclusive(String code, Reward reward, Condition... conditions) {
    return promotion(code, false, reward, conditions);
  }

  private static Promotion promotion(
      String code, boolean stackable, Reward reward, Condition... conditions) {
    return new Promotion(
        code, code, code, Instant.MIN, Instant.MAX, 0, stackable, List.of(conditions), reward);
  }

  private static LineItem item(String sku, int quantity, long cents) {
    return new LineItem(sku, quantity, cents);
  }

  private static PurchaseRecorded purchase(String tier, String channel, LineItem... items) {
    long total = List.of(items).stream().mapToLong(LineItem::totalCents).sum();
    return new PurchaseRecorded(
        UUID.randomUUID(),
        UUID.randomUUID(),
        "order-1",
        tier,
        channel,
        "USD",
        total,
        total / 100,
        List.of(items),
        Instant.EPOCH);
  }
}
