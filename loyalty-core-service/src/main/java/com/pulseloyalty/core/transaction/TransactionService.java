package com.pulseloyalty.core.transaction;

import static net.logstash.logback.argument.StructuredArguments.kv;

import com.pulseloyalty.commons.events.BonusAwardRequested;
import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.commons.messaging.FraudReviewTask;
import com.pulseloyalty.commons.messaging.NotificationTask.Template;
import com.pulseloyalty.core.account.EntryType;
import com.pulseloyalty.core.account.LedgerEntry;
import com.pulseloyalty.core.account.LedgerEntryRepository;
import com.pulseloyalty.core.account.LoyaltyAccount;
import com.pulseloyalty.core.account.LoyaltyAccountRepository;
import com.pulseloyalty.core.account.MemberNotFoundException;
import com.pulseloyalty.core.account.MemberRepository;
import com.pulseloyalty.core.account.Tier;
import com.pulseloyalty.core.idempotency.IdempotencyGuard;
import com.pulseloyalty.core.idempotency.IdempotencyGuard.Outcome;
import com.pulseloyalty.core.outbox.Outbox;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Earns, burns and awards points.
 *
 * <p>Every write follows the same steps in one Oracle transaction: lock the account, check for a
 * replay, append a ledger entry, and record the resulting messages in the outbox.
 */
@Service
public class TransactionService {

  private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

  private final LoyaltyAccountRepository accounts;
  private final MemberRepository members;
  private final LedgerEntryRepository ledger;
  private final IdempotencyGuard idempotency;
  private final Outbox outbox;
  private final RedemptionProperties redemption;
  private final MeterRegistry meters;
  private final Clock clock;

  TransactionService(
      LoyaltyAccountRepository accounts,
      MemberRepository members,
      LedgerEntryRepository ledger,
      IdempotencyGuard idempotency,
      Outbox outbox,
      RedemptionProperties redemption,
      MeterRegistry meters,
      Clock clock) {
    this.accounts = accounts;
    this.members = members;
    this.ledger = ledger;
    this.idempotency = idempotency;
    this.outbox = outbox;
    this.redemption = redemption;
    this.meters = meters;
    this.clock = clock;
  }

  @Transactional
  public Outcome<TransactionReceipt> recordPurchase(
      UUID memberId, String idempotencyKey, PurchaseCommand command) {
    var account = lock(memberId);
    return idempotency.once(
        memberId, idempotencyKey, command, TransactionReceipt.class, () -> earn(account, command));
  }

  @Transactional
  public Outcome<TransactionReceipt> redeem(
      UUID memberId, String idempotencyKey, RedemptionCommand command) {
    var account = lock(memberId);
    return idempotency.once(
        memberId, idempotencyKey, command, TransactionReceipt.class, () -> burn(account, command));
  }

  /**
   * Posts a promotional bonus. Returns false if this promotion already paid out for the order,
   * which happens whenever Kafka redelivers the request.
   */
  @Transactional
  public boolean awardBonus(BonusAwardRequested request) {
    var account = lock(request.memberId());
    if (ledger.existsByEntryTypeAndSourceRef(EntryType.BONUS, request.sourceRef())) {
      log.info("Ignoring duplicate bonus award", kv("sourceRef", request.sourceRef()));
      return false;
    }
    Tier tierBefore = account.getTier();
    var entry =
        account.credit(
            EntryType.BONUS,
            request.bonusPoints(),
            request.sourceRef(),
            request.promotionName(),
            clock.instant());
    post(entry, account);
    notifyMember(
        account,
        Template.BONUS_AWARDED,
        Map.of(
            "points", Long.toString(request.bonusPoints()),
            "promotion", request.promotionName()));
    notifyOnUpgrade(account, tierBefore);
    return true;
  }

  @Transactional(readOnly = true)
  public Slice<LedgerEntry> history(UUID memberId, long beforeVersion, int limit) {
    if (!accounts.existsById(memberId)) {
      throw new MemberNotFoundException(memberId);
    }
    return ledger.findByMemberIdAndLedgerVersionLessThanOrderByLedgerVersionDesc(
        memberId, beforeVersion, PageRequest.ofSize(limit));
  }

  private TransactionReceipt earn(LoyaltyAccount account, PurchaseCommand command) {
    if (ledger.existsByEntryTypeAndSourceRef(EntryType.EARN, command.orderId())) {
      throw new DuplicateOrderException(command.orderId());
    }
    Instant now = clock.instant();
    Tier tierBefore = account.getTier();
    long totalCents = command.totalCents();
    long points = tierBefore.pointsForSpend(totalCents);
    var entry =
        account.credit(
            EntryType.EARN, points, command.orderId(), "Purchase " + command.orderId(), now);
    post(entry, account);
    outbox.purchaseRecorded(
        new PurchaseRecorded(
            UUID.randomUUID(),
            account.getMemberId(),
            command.orderId(),
            tierBefore.name(),
            command.channel().name(),
            command.currency(),
            totalCents,
            points,
            command.items(),
            now));
    notifyOnUpgrade(account, tierBefore);
    return TransactionReceipt.of(entry, account);
  }

  private TransactionReceipt burn(LoyaltyAccount account, RedemptionCommand command) {
    Instant now = clock.instant();
    UUID redemptionId = UUID.randomUUID();
    var entry =
        account.debit(
            command.points(), redemptionId.toString(), "Reward " + command.rewardCode(), now);
    post(entry, account);
    notifyMember(
        account,
        Template.REDEMPTION_CONFIRMED,
        Map.of("points", Long.toString(command.points()), "reward", command.rewardCode()));
    if (command.points() >= redemption.fraudReviewThreshold()) {
      outbox.requestFraudReview(
          new FraudReviewTask(
              UUID.randomUUID(),
              account.getMemberId(),
              redemptionId,
              command.points(),
              "Redemption at or above " + redemption.fraudReviewThreshold() + " points",
              now));
    }
    return TransactionReceipt.of(entry, account);
  }

  private LoyaltyAccount lock(UUID memberId) {
    return accounts
        .findForUpdate(memberId)
        .orElseThrow(() -> new MemberNotFoundException(memberId));
  }

  private void post(LedgerEntry entry, LoyaltyAccount account) {
    ledger.save(entry);
    outbox.pointsPosted(entry, account);
    afterCommit(
        () -> {
          String type = entry.getEntryType().name().toLowerCase();
          meters
              .counter("loyalty.points.posted", "type", type)
              .increment(Math.abs(entry.getPoints()));
          meters.counter("loyalty.transactions", "type", type).increment();
          log.info(
              "Ledger entry posted",
              kv("memberId", entry.getMemberId()),
              kv("entryType", entry.getEntryType()),
              kv("points", entry.getPoints()),
              kv("balanceAfter", entry.getBalanceAfter()),
              kv("ledgerVersion", entry.getLedgerVersion()));
        });
  }

  private void notifyOnUpgrade(LoyaltyAccount account, Tier before) {
    if (account.getTier().compareTo(before) > 0) {
      notifyMember(account, Template.TIER_UPGRADED, Map.of("tier", account.getTier().name()));
    }
  }

  private void notifyMember(
      LoyaltyAccount account, Template template, Map<String, String> parameters) {
    outbox.notify(members.getReferenceById(account.getMemberId()), template, parameters);
  }

  /** Metrics and logs describe committed facts, so they wait for the commit. */
  private static void afterCommit(Runnable action) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      action.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            action.run();
          }
        });
  }
}
