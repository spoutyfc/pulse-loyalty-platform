package com.pulseloyalty.promo.promotion;

import java.time.Instant;
import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

public interface PromotionRepository extends MongoRepository<Promotion, String> {

  /** Promotions whose window contains the instant, highest priority first. */
  @Query(
      value = "{ 'validFrom': { $lte: ?0 }, 'validTo': { $gt: ?0 } }",
      sort = "{ 'priority': -1, '_id': 1 }")
  List<Promotion> findActiveAt(Instant instant);
}
