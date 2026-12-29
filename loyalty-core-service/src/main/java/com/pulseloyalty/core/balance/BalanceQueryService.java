package com.pulseloyalty.core.balance;

import com.google.cloud.spanner.SpannerException;
import com.pulseloyalty.core.account.LoyaltyAccountRepository;
import com.pulseloyalty.core.account.MemberNotFoundException;
import com.pulseloyalty.core.balance.BalanceView.Source;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reads balances from Spanner, and from the Oracle ledger when Spanner fails or has no row yet.
 * Redemptions never use this path: they check the locked Oracle row.
 */
@Service
public class BalanceQueryService {

  private static final Logger log = LoggerFactory.getLogger(BalanceQueryService.class);

  private final SpannerBalanceStore spanner;
  private final LoyaltyAccountRepository accounts;
  private final MeterRegistry meters;

  BalanceQueryService(
      SpannerBalanceStore spanner, LoyaltyAccountRepository accounts, MeterRegistry meters) {
    this.spanner = spanner;
    this.accounts = accounts;
    this.meters = meters;
  }

  public BalanceView balanceOf(UUID memberId) {
    return fromSpanner(memberId).orElseGet(() -> fromOracle(memberId));
  }

  private Optional<BalanceView> fromSpanner(UUID memberId) {
    try {
      Optional<BalanceView> balance = spanner.find(memberId);
      if (balance.isEmpty()) {
        countFallback("not_projected");
      }
      return balance;
    } catch (SpannerException e) {
      log.warn("Spanner read failed with {}; answering from Oracle", e.getErrorCode());
      countFallback("unavailable");
      return Optional.empty();
    }
  }

  private BalanceView fromOracle(UUID memberId) {
    return accounts
        .findById(memberId)
        .map(
            account ->
                new BalanceView(
                    account.getMemberId(),
                    account.getTier(),
                    account.getPointsBalance(),
                    account.getLifetimePoints(),
                    account.getLedgerVersion(),
                    account.getUpdatedAt(),
                    Source.ORACLE))
        .orElseThrow(() -> new MemberNotFoundException(memberId));
  }

  private void countFallback(String reason) {
    meters.counter("loyalty.balance.fallback", "reason", reason).increment();
  }
}
