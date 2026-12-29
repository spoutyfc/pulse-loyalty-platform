package com.pulseloyalty.promo;

import com.pulseloyalty.promo.catalog.Product;
import com.pulseloyalty.promo.catalog.ProductRepository;
import com.pulseloyalty.promo.promotion.Condition.CategoryIn;
import com.pulseloyalty.promo.promotion.Condition.ChannelIn;
import com.pulseloyalty.promo.promotion.Condition.MinimumSpend;
import com.pulseloyalty.promo.promotion.Condition.TierIn;
import com.pulseloyalty.promo.promotion.Promotion;
import com.pulseloyalty.promo.promotion.PromotionRepository;
import com.pulseloyalty.promo.promotion.Reward.FlatPoints;
import com.pulseloyalty.promo.promotion.Reward.PointsPerDollar;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Sample catalog and promotions for local use. Existing documents are left alone. */
@Component
@ConditionalOnProperty("pulse.demo-data.enabled")
class DemoData implements ApplicationRunner {

  private final ProductRepository products;
  private final PromotionRepository promotions;
  private final Clock clock;

  DemoData(ProductRepository products, PromotionRepository promotions, Clock clock) {
    this.products = products;
    this.promotions = promotions;
    this.clock = clock;
  }

  @Override
  public void run(ApplicationArguments args) {
    List.of(
            new Product(
                "COF-ETH-1KG",
                "Ethiopia Yirgacheffe 1kg",
                "coffee",
                "Pulse Roasters",
                Map.of("roast", "light", "weightGrams", 1000)),
            new Product(
                "COF-COL-500G",
                "Colombia Huila 500g",
                "coffee",
                "Pulse Roasters",
                Map.of("roast", "medium", "weightGrams", 500)),
            new Product(
                "APP-HOOD-M",
                "Organic Cotton Hoodie",
                "apparel",
                "Northline",
                Map.of("size", "M", "material", "organic cotton")),
            new Product(
                "HOM-KETTLE",
                "Gooseneck Kettle",
                "home",
                "Brewline",
                Map.of("capacityMl", 900, "voltage", 120)))
        .stream()
        .filter(product -> !products.existsById(product.sku()))
        .forEach(products::insert);

    Instant from = clock.instant().minus(Duration.ofDays(1));
    Instant to = from.plus(Duration.ofDays(365));
    List.of(
            new Promotion(
                "COFFEE-5X",
                "5 extra points per dollar on coffee",
                "Earn 5 extra points for every dollar spent on coffee, up to 1,000 points.",
                from,
                to,
                100,
                true,
                List.of(new CategoryIn(Set.of("coffee"))),
                new PointsPerDollar(5, 1_000)),
            new Promotion(
                "SPEND-100",
                "Spend $100, get 250 points",
                "Get 250 bonus points on any purchase of $100 or more.",
                from,
                to,
                50,
                true,
                List.of(new MinimumSpend(10_000)),
                new FlatPoints(250)),
            new Promotion(
                "GOLD-MOBILE",
                "Gold app bonus",
                "Gold and Platinum members get 100 points on every purchase in the app.",
                from,
                to,
                10,
                true,
                List.of(new TierIn(Set.of("GOLD", "PLATINUM")), new ChannelIn(Set.of("MOBILE"))),
                new FlatPoints(100)))
        .stream()
        .filter(promotion -> !promotions.existsById(promotion.code()))
        .forEach(promotions::insert);
  }
}
