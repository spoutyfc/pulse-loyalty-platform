package com.pulseloyalty.promo.evaluation;

import java.util.List;
import java.util.UUID;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface PromotionEvaluationRepository extends MongoRepository<PromotionEvaluation, UUID> {

  List<PromotionEvaluation> findByOrderId(String orderId);
}
