package com.pulseloyalty.promo.evaluation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/evaluations")
@Tag(name = "Evaluations")
class EvaluationController {

  private final PromotionEvaluationRepository evaluations;

  EvaluationController(PromotionEvaluationRepository evaluations) {
    this.evaluations = evaluations;
  }

  @GetMapping
  @Operation(summary = "Explain why an order did or did not receive a bonus")
  List<PromotionEvaluation> forOrder(@RequestParam String orderId) {
    return evaluations.findByOrderId(orderId);
  }
}
