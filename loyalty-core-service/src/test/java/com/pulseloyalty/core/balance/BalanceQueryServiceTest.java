package com.pulseloyalty.core.balance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.cloud.spanner.ErrorCode;
import com.google.cloud.spanner.SpannerExceptionFactory;
import com.pulseloyalty.core.account.EntryType;
import com.pulseloyalty.core.account.LoyaltyAccount;
import com.pulseloyalty.core.account.LoyaltyAccountRepository;
import com.pulseloyalty.core.account.MemberNotFoundException;
import com.pulseloyalty.core.account.Tier;
import com.pulseloyalty.core.balance.BalanceView.Source;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BalanceQueryServiceTest {

  private static final UUID MEMBER = UUID.randomUUID();

  @Mock private SpannerBalanceStore spanner;
  @Mock private LoyaltyAccountRepository accounts;
  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private BalanceQueryService service;

  @BeforeEach
  void setUp() {
    service = new BalanceQueryService(spanner, accounts, meters);
  }

  @Test
  void answersFromSpannerWithoutTouchingOracle() {
    var projected = new BalanceView(MEMBER, Tier.GOLD, 1, 2, 3, Instant.EPOCH, Source.SPANNER);
    when(spanner.find(MEMBER)).thenReturn(Optional.of(projected));

    assertThat(service.balanceOf(MEMBER)).isEqualTo(projected);
    verifyNoInteractions(accounts);
  }

  @Test
  void fallsBackToOracleWhenSpannerIsUnavailable() {
    when(spanner.find(MEMBER))
        .thenThrow(SpannerExceptionFactory.newSpannerException(ErrorCode.UNAVAILABLE, "down"));
    when(accounts.findById(MEMBER)).thenReturn(Optional.of(accountWith(75)));

    var balance = service.balanceOf(MEMBER);

    assertThat(balance.source()).isEqualTo(Source.ORACLE);
    assertThat(balance.pointsBalance()).isEqualTo(75);
    assertThat(meters.counter("loyalty.balance.fallback", "reason", "unavailable").count())
        .isEqualTo(1);
  }

  @Test
  void reportsAnUnknownMember() {
    when(spanner.find(MEMBER)).thenReturn(Optional.empty());
    when(accounts.findById(MEMBER)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.balanceOf(MEMBER)).isInstanceOf(MemberNotFoundException.class);
  }

  private static LoyaltyAccount accountWith(long points) {
    var account = LoyaltyAccount.open(MEMBER, Instant.EPOCH);
    account.credit(EntryType.EARN, points, "order", "Purchase", Instant.EPOCH);
    return account;
  }
}
