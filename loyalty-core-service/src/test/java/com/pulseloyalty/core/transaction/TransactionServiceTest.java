package com.pulseloyalty.core.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.pulseloyalty.commons.events.BonusAwardRequested;
import com.pulseloyalty.commons.events.PurchaseRecorded;
import com.pulseloyalty.commons.events.PurchaseRecorded.LineItem;
import com.pulseloyalty.commons.messaging.FraudReviewTask;
import com.pulseloyalty.commons.messaging.NotificationTask.Template;
import com.pulseloyalty.core.account.EntryType;
import com.pulseloyalty.core.account.InsufficientPointsException;
import com.pulseloyalty.core.account.LedgerEntryRepository;
import com.pulseloyalty.core.account.LoyaltyAccount;
import com.pulseloyalty.core.account.LoyaltyAccountRepository;
import com.pulseloyalty.core.account.MemberNotFoundException;
import com.pulseloyalty.core.account.MemberRepository;
import com.pulseloyalty.core.account.Tier;
import com.pulseloyalty.core.idempotency.IdempotencyGuard;
import com.pulseloyalty.core.idempotency.IdempotencyGuard.Outcome;
import com.pulseloyalty.core.outbox.Outbox;
import com.pulseloyalty.core.transaction.PurchaseCommand.Channel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TransactionServiceTest {

  private static final Instant NOW = Instant.parse("2026-01-15T10:00:00Z");
  private static final UUID MEMBER = UUID.randomUUID();

  @Mock private LoyaltyAccountRepository accounts;
  @Mock private MemberRepository members;
  @Mock private LedgerEntryRepository ledger;
  @Mock private IdempotencyGuard idempotency;
  @Mock private Outbox outbox;

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private final LoyaltyAccount account = LoyaltyAccount.open(MEMBER, NOW);
  private TransactionService service;

  @BeforeEach
  void setUp() {
    service =
        new TransactionService(
            accounts,
            members,
            ledger,
            idempotency,
            outbox,
            new RedemptionProperties(10_000),
            meters,
            Clock.fixed(NOW, ZoneOffset.UTC));
    when(accounts.findForUpdate(MEMBER)).thenReturn(Optional.of(account));
    when(idempotency.once(any(), any(), any(), any(), any()))
        .thenAnswer(call -> new Outcome<>(call.<Supplier<?>>getArgument(4).get(), false));
  }

  @Test
  void purchaseEarnsPointsAndPublishesBothEvents() {
    var receipt = service.recordPurchase(MEMBER, "k", purchase("order-1", 12_550)).value();

    assertThat(receipt.points()).isEqualTo(125);
    assertThat(receipt.balanceAfter()).isEqualTo(125);
    assertThat(receipt.type()).isEqualTo(EntryType.EARN);
    var event = ArgumentCaptor.forClass(PurchaseRecorded.class);
    verify(outbox).purchaseRecorded(event.capture());
    assertThat(event.getValue().totalCents()).isEqualTo(12_550);
    assertThat(event.getValue().basePoints()).isEqualTo(125);
    verify(outbox).pointsPosted(any(), eq(account));
    assertThat(meters.counter("loyalty.points.posted", "type", "earn").count()).isEqualTo(125);
  }

  @Test
  void purchaseThatCrossesAThresholdNotifiesAboutTheNewTier() {
    service.recordPurchase(MEMBER, "k", purchase("order-1", 100_000));

    assertThat(account.getTier()).isEqualTo(Tier.SILVER);
    verify(outbox).notify(any(), eq(Template.TIER_UPGRADED), eq(Map.of("tier", "SILVER")));
  }

  @Test
  void anOrderEarnsOnlyOnceEvenUnderANewIdempotencyKey() {
    when(ledger.existsByEntryTypeAndSourceRef(EntryType.EARN, "order-1")).thenReturn(true);

    assertThatThrownBy(() -> service.recordPurchase(MEMBER, "k2", purchase("order-1", 100)))
        .isInstanceOf(DuplicateOrderException.class);

    verify(ledger, never()).save(any());
  }

  @Test
  void redemptionBelowTheThresholdIsNotReviewed() {
    account.credit(EntryType.EARN, 20_000, "seed", "seed", NOW);

    service.redeem(MEMBER, "k", new RedemptionCommand(9_999, "GIFT"));

    verify(outbox, never()).requestFraudReview(any());
    verify(outbox).notify(any(), eq(Template.REDEMPTION_CONFIRMED), anyMap());
  }

  @Test
  void largeRedemptionIsSentToFraudReview() {
    account.credit(EntryType.EARN, 20_000, "seed", "seed", NOW);

    service.redeem(MEMBER, "k", new RedemptionCommand(10_000, "GIFT"));

    var task = ArgumentCaptor.forClass(FraudReviewTask.class);
    verify(outbox).requestFraudReview(task.capture());
    assertThat(task.getValue().points()).isEqualTo(10_000);
    assertThat(account.getPointsBalance()).isEqualTo(10_000);
  }

  @Test
  void overdraftWritesNothing() {
    assertThatThrownBy(() -> service.redeem(MEMBER, "k", new RedemptionCommand(1, "GIFT")))
        .isInstanceOf(InsufficientPointsException.class);

    verify(ledger, never()).save(any());
    verify(outbox, never()).pointsPosted(any(), any());
  }

  @Test
  void bonusIsAwardedOncePerPromotionAndOrder() {
    var request =
        new BonusAwardRequested(
            UUID.randomUUID(), MEMBER, "order-1", "SUMMER", "Summer bonus", 250, NOW);
    assertThat(service.awardBonus(request)).isTrue();
    when(ledger.existsByEntryTypeAndSourceRef(EntryType.BONUS, "SUMMER:order-1")).thenReturn(true);

    assertThat(service.awardBonus(request)).isFalse();

    assertThat(account.getPointsBalance()).isEqualTo(250);
  }

  @Test
  void unknownMemberIsReported() {
    var unknown = UUID.randomUUID();

    assertThatThrownBy(() -> service.redeem(unknown, "k", new RedemptionCommand(1, "GIFT")))
        .isInstanceOf(MemberNotFoundException.class);
  }

  private static PurchaseCommand purchase(String orderId, long cents) {
    return new PurchaseCommand(
        orderId, Channel.WEB, "USD", List.of(new LineItem("SKU-1", 1, cents)));
  }
}
