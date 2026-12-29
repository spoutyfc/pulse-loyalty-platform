package com.pulseloyalty.core.balance;

import com.pulseloyalty.commons.events.PointsPosted;
import com.pulseloyalty.commons.events.Topics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Keeps the Spanner projection in step with the Oracle ledger. */
@Component
class BalanceProjector {

  private final SpannerBalanceStore balances;
  private final Timer lag;
  private final Clock clock;

  BalanceProjector(SpannerBalanceStore balances, MeterRegistry meters, Clock clock) {
    this.balances = balances;
    this.clock = clock;
    this.lag =
        Timer.builder("loyalty.balance.projection.lag")
            .description("Time from ledger commit to visibility in Spanner")
            .publishPercentileHistogram()
            .register(meters);
  }

  @KafkaListener(topics = Topics.POINTS, groupId = "loyalty-core.balance-projector")
  void onPointsPosted(PointsPosted event) {
    if (balances.apply(event)) {
      lag.record(Duration.between(event.occurredAt(), clock.instant()));
    }
  }
}
