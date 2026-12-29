package com.pulseloyalty.core.transaction;

import com.pulseloyalty.commons.events.BonusAwardRequested;
import com.pulseloyalty.commons.events.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Posts bonuses that the promo engine asks for. */
@Component
class BonusAwardListener {

  private final TransactionService transactions;

  BonusAwardListener(TransactionService transactions) {
    this.transactions = transactions;
  }

  @KafkaListener(topics = Topics.BONUS_AWARDS, groupId = "loyalty-core.bonus-awards")
  void onBonusAwardRequested(BonusAwardRequested request) {
    transactions.awardBonus(request);
  }
}
