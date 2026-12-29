package com.pulseloyalty.promo.promotion;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.constraints.Positive;
import org.springframework.data.annotation.TypeAlias;

/** What a matching promotion pays, on top of the base points the purchase already earned. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
  @JsonSubTypes.Type(value = Reward.FlatPoints.class, name = "FLAT_POINTS"),
  @JsonSubTypes.Type(value = Reward.PointsPerDollar.class, name = "POINTS_PER_DOLLAR")
})
public sealed interface Reward {

  @TypeAlias("FLAT_POINTS")
  record FlatPoints(@Positive long points) implements Reward {}

  /** Paid per whole dollar of eligible spend, up to {@code maximumPoints}. */
  @TypeAlias("POINTS_PER_DOLLAR")
  record PointsPerDollar(@Positive long points, @Positive long maximumPoints) implements Reward {}
}
