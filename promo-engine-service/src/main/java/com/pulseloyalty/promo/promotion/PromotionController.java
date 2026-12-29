package com.pulseloyalty.promo.promotion;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/promotions")
@Tag(name = "Promotions")
class PromotionController {

  record CreatePromotionRequest(
      @NotBlank @Pattern(regexp = "[A-Z0-9_-]{3,40}") String code,
      @NotBlank @Size(max = 120) String name,
      @NotBlank @Size(max = 500) String description,
      @NotNull Instant validFrom,
      @NotNull Instant validTo,
      int priority,
      boolean stackable,
      @NotNull @Size(max = 10) List<@Valid @NotNull Condition> conditions,
      @NotNull @Valid Reward reward) {

    @AssertTrue(message = "validTo must be after validFrom")
    boolean isWindowValid() {
      return validFrom == null || validTo == null || validTo.isAfter(validFrom);
    }

    Promotion toPromotion() {
      return new Promotion(
          code,
          name,
          description,
          validFrom,
          validTo,
          priority,
          stackable,
          List.copyOf(conditions),
          reward);
    }
  }

  private final PromotionRepository promotions;
  private final Clock clock;

  PromotionController(PromotionRepository promotions, Clock clock) {
    this.promotions = promotions;
    this.clock = clock;
  }

  @PostMapping
  @Operation(summary = "Create a promotion", description = "Codes cannot be reused.")
  ResponseEntity<Promotion> create(@Valid @RequestBody CreatePromotionRequest request) {
    try {
      Promotion created = promotions.insert(request.toPromotion());
      return ResponseEntity.created(URI.create("/api/v1/promotions/" + created.code()))
          .body(created);
    } catch (DuplicateKeyException e) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Promotion %s already exists".formatted(request.code()), e);
    }
  }

  @GetMapping("/{code}")
  @Operation(summary = "Get a promotion")
  Promotion get(@PathVariable String code) {
    return promotions
        .findById(code)
        .orElseThrow(
            () ->
                new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Promotion %s does not exist".formatted(code)));
  }

  @GetMapping("/active")
  @Operation(
      summary = "List active promotions, highest priority first",
      description = "With a tier, leaves out promotions that members of the tier cannot use.")
  List<Promotion> active(@RequestParam(required = false) String tier) {
    return promotions.findActiveAt(clock.instant()).stream()
        .filter(promotion -> tier == null || openTo(promotion, tier))
        .toList();
  }

  private static boolean openTo(Promotion promotion, String tier) {
    return promotion.conditions().stream()
        .allMatch(
            condition ->
                !(condition instanceof Condition.TierIn(var tiers)) || tiers.contains(tier));
  }
}
