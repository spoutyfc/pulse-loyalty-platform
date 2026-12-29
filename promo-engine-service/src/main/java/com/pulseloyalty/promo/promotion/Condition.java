package com.pulseloyalty.promo.promotion;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import java.util.Set;
import org.springframework.data.annotation.TypeAlias;

/**
 * One requirement of a promotion. A promotion applies when all of its conditions hold.
 *
 * <p>Sealed, so adding a condition type fails to compile until {@link PromotionEvaluator} handles
 * it.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
  @JsonSubTypes.Type(value = Condition.MinimumSpend.class, name = "MINIMUM_SPEND"),
  @JsonSubTypes.Type(value = Condition.CategoryIn.class, name = "CATEGORY_IN"),
  @JsonSubTypes.Type(value = Condition.TierIn.class, name = "TIER_IN"),
  @JsonSubTypes.Type(value = Condition.ChannelIn.class, name = "CHANNEL_IN")
})
public sealed interface Condition {

  /** Spend on eligible items, after any {@link CategoryIn} filter. */
  @TypeAlias("MINIMUM_SPEND")
  record MinimumSpend(@Positive long cents) implements Condition {}

  /** Limits the promotion, and the spend it rewards, to items in these categories. */
  @TypeAlias("CATEGORY_IN")
  record CategoryIn(@NotEmpty Set<String> categories) implements Condition {}

  @TypeAlias("TIER_IN")
  record TierIn(@NotEmpty Set<String> tiers) implements Condition {}

  @TypeAlias("CHANNEL_IN")
  record ChannelIn(@NotEmpty Set<String> channels) implements Condition {}
}
