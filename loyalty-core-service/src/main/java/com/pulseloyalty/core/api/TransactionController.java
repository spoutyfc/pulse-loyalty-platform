package com.pulseloyalty.core.api;

import com.pulseloyalty.commons.events.PurchaseRecorded.LineItem;
import com.pulseloyalty.core.account.EntryType;
import com.pulseloyalty.core.account.LedgerEntry;
import com.pulseloyalty.core.idempotency.IdempotencyGuard.Outcome;
import com.pulseloyalty.core.transaction.PurchaseCommand;
import com.pulseloyalty.core.transaction.PurchaseCommand.Channel;
import com.pulseloyalty.core.transaction.RedemptionCommand;
import com.pulseloyalty.core.transaction.TransactionReceipt;
import com.pulseloyalty.core.transaction.TransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members/{memberId}")
@Tag(name = "Transactions")
class TransactionController {

  static final String IDEMPOTENCY_KEY = "Idempotency-Key";
  static final String REPLAYED = "Idempotency-Replayed";

  record PurchaseRequest(
      @NotBlank @Size(max = 64) String orderId,
      @NotNull Channel channel,
      @NotBlank @Pattern(regexp = "USD", message = "must be USD") String currency,
      @NotEmpty @Size(max = 200) List<@Valid @NotNull Item> items) {

    record Item(
        @NotBlank @Size(max = 64) String sku,
        @Min(1) @Max(1_000) int quantity,
        @Min(0) @Max(100_000_000) long unitPriceCents) {}

    PurchaseCommand toCommand() {
      return new PurchaseCommand(
          orderId,
          channel,
          currency,
          items.stream()
              .map(item -> new LineItem(item.sku(), item.quantity(), item.unitPriceCents()))
              .toList());
    }
  }

  record RedemptionRequest(
      @Min(1) @Max(10_000_000) long points, @NotBlank @Size(max = 64) String rewardCode) {}

  record LedgerEntryResponse(
      UUID id,
      EntryType type,
      long points,
      long balanceAfter,
      long ledgerVersion,
      String description,
      Instant occurredAt) {

    static LedgerEntryResponse of(LedgerEntry entry) {
      return new LedgerEntryResponse(
          entry.getId(),
          entry.getEntryType(),
          entry.getPoints(),
          entry.getBalanceAfter(),
          entry.getLedgerVersion(),
          entry.getDescription(),
          entry.getOccurredAt());
    }
  }

  /** {@code nextCursor} is null on the last page. */
  record HistoryPage(List<LedgerEntryResponse> items, Long nextCursor) {}

  private final TransactionService transactions;

  TransactionController(TransactionService transactions) {
    this.transactions = transactions;
  }

  @PostMapping("/purchases")
  @Operation(
      summary = "Record a purchase and earn points",
      description = "Repeating a request with the same Idempotency-Key returns the first response.")
  ResponseEntity<TransactionReceipt> purchase(
      @PathVariable UUID memberId,
      @RequestHeader(IDEMPOTENCY_KEY) @NotBlank @Size(max = 100) String idempotencyKey,
      @Valid @RequestBody PurchaseRequest request) {
    return respond(transactions.recordPurchase(memberId, idempotencyKey, request.toCommand()));
  }

  @PostMapping("/redemptions")
  @Operation(
      summary = "Redeem points for a reward",
      description = "Repeating a request with the same Idempotency-Key returns the first response.")
  ResponseEntity<TransactionReceipt> redeem(
      @PathVariable UUID memberId,
      @RequestHeader(IDEMPOTENCY_KEY) @NotBlank @Size(max = 100) String idempotencyKey,
      @Valid @RequestBody RedemptionRequest request) {
    return respond(
        transactions.redeem(
            memberId,
            idempotencyKey,
            new RedemptionCommand(request.points(), request.rewardCode())));
  }

  @GetMapping("/transactions")
  @Operation(
      summary = "List ledger entries, newest first",
      description = "Pass nextCursor as cursor to get the following page.")
  HistoryPage history(
      @PathVariable UUID memberId,
      @RequestParam(required = false) @Min(1) Long cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
    long before = cursor == null ? Long.MAX_VALUE : cursor;
    var entries = transactions.history(memberId, before, limit + 1);
    boolean hasMore = entries.size() > limit;
    var page = entries.stream().limit(limit).map(LedgerEntryResponse::of).toList();
    return new HistoryPage(page, hasMore ? page.getLast().ledgerVersion() : null);
  }

  private static ResponseEntity<TransactionReceipt> respond(Outcome<TransactionReceipt> outcome) {
    return ResponseEntity.status(outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
        .header(REPLAYED, Boolean.toString(outcome.replayed()))
        .body(outcome.value());
  }
}
