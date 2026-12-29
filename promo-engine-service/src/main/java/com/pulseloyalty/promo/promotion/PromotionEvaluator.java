package com.pulseloyalty.promo.promotion;

import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.commons.events.PurchaseRecorded.LineItem;
import com.pulseloyalty.promo.promotion.Condition.CategoryIn;
import com.pulseloyalty.promo.promotion.Condition.ChannelIn;
import com.pulseloyalty.promo.promotion.Condition.MinimumSpend;
import com.pulseloyalty.promo.promotion.Condition.TierIn;
import com.pulseloyalty.promo.promotion.Reward.FlatPoints;
import com.pulseloyalty.promo.promotion.Reward.PointsPerDollar;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Decides which promotions a purchase qualifies for. Pure: no I/O and no clock. */
@Component
public class PromotionEvaluator {

  public record Award(String promotionCode, String promotionName, long points) {}

  /**
   * @param candidates active promotions, highest priority first
   * @param categoryBySku catalog categories; items missing here match no category condition
   * @return awards in priority order. An exclusive promotion wins only if nothing with a higher
   *     priority matched, and then it is the only award.
   */
  public List<Award> evaluate(
      PurchaseRecorded purchase, List<Promotion> candidates, Map<String, String> categoryBySku) {
    List<Award> awards = new ArrayList<>();
    for (Promotion promotion : candidates) {
      if (!promotion.stackable() && !awards.isEmpty()) {
        continue;
      }
      long points = pointsFor(promotion, purchase, categoryBySku);
      if (points > 0) {
        awards.add(new Award(promotion.code(), promotion.name(), points));
        if (!promotion.stackable()) {
          break;
        }
      }
    }
    return List.copyOf(awards);
  }

  private long pointsFor(
      Promotion promotion, PurchaseRecorded purchase, Map<String, String> categoryBySku) {
    long eligibleCents = eligibleCents(promotion, purchase, categoryBySku);
    boolean applies =
        eligibleCents > 0
            && promotion.conditions().stream()
                .allMatch(condition -> holds(condition, purchase, eligibleCents));
    if (!applies) {
      return 0;
    }
    return switch (promotion.reward()) {
      case FlatPoints(long points) -> points;
      case PointsPerDollar(long points, long maximumPoints) ->
          Math.min(maximumPoints, Math.multiplyExact(eligibleCents / 100, points));
    };
  }

  private static boolean holds(Condition condition, PurchaseRecorded purchase, long eligibleCents) {
    return switch (condition) {
      case MinimumSpend(long cents) -> eligibleCents >= cents;
      case TierIn(var tiers) -> tiers.contains(purchase.tier());
      case ChannelIn(var channels) -> channels.contains(purchase.channel());
      // Already applied while computing the eligible spend.
      case CategoryIn ignored -> true;
    };
  }

  private static long eligibleCents(
      Promotion promotion, PurchaseRecorded purchase, Map<String, String> categoryBySku) {
    return purchase.items().stream()
        .filter(item -> inEveryCategoryFilter(promotion, categoryBySku.get(item.sku())))
        .mapToLong(LineItem::totalCents)
        .sum();
  }

  private static boolean inEveryCategoryFilter(Promotion promotion, String category) {
    return promotion.conditions().stream()
        .filter(CategoryIn.class::isInstance)
        .map(CategoryIn.class::cast)
        .allMatch(filter -> category != null && filter.categories().contains(category));
  }
}
