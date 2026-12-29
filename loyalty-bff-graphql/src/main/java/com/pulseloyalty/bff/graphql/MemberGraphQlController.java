package com.pulseloyalty.bff.graphql;

import com.pulseloyalty.bff.client.CoreClient;
import com.pulseloyalty.bff.client.CoreClient.Balance;
import com.pulseloyalty.bff.client.CoreClient.Enrollment;
import com.pulseloyalty.bff.client.CoreClient.Member;
import com.pulseloyalty.bff.client.CoreClient.Purchase;
import com.pulseloyalty.bff.client.CoreClient.Redemption;
import com.pulseloyalty.bff.client.CoreClient.TransactionPage;
import com.pulseloyalty.bff.client.CoreClient.TransactionReceipt;
import com.pulseloyalty.bff.client.PromotionClient;
import com.pulseloyalty.bff.client.PromotionClient.Promotion;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

/**
 * Resolves the schema. The nested member fields are separate resolvers that run in parallel on
 * virtual threads, and only when the client selects them. They are nullable, so one failing service
 * costs the client one field rather than the whole response.
 */
@Controller
class MemberGraphQlController {

  record PurchaseInput(
      UUID memberId,
      String idempotencyKey,
      String orderId,
      String channel,
      String currency,
      List<Purchase.Item> items) {}

  record RedemptionInput(UUID memberId, String idempotencyKey, long points, String rewardCode) {}

  private final CoreClient core;
  private final PromotionClient promotions;

  MemberGraphQlController(CoreClient core, PromotionClient promotions) {
    this.core = core;
    this.promotions = promotions;
  }

  @QueryMapping
  Member member(@Argument UUID id) {
    return core.member(id);
  }

  @QueryMapping
  List<Promotion> activePromotions(@Argument String tier) {
    return promotions.active(tier);
  }

  @SchemaMapping
  Balance balance(Member member) {
    return core.balance(member.id());
  }

  @SchemaMapping(typeName = "Balance", field = "points")
  long points(Balance balance) {
    return balance.pointsBalance();
  }

  @SchemaMapping
  TransactionPage transactions(Member member, @Argument int first, @Argument Long after) {
    return core.transactions(member.id(), first, after);
  }

  @SchemaMapping(typeName = "Member", field = "activePromotions")
  List<Promotion> memberPromotions(Member member) {
    return promotions.active(member.tier());
  }

  @MutationMapping
  Member enrollMember(@Argument Enrollment input) {
    return core.enroll(input);
  }

  @MutationMapping
  TransactionReceipt recordPurchase(@Argument PurchaseInput input) {
    return core.purchase(
        input.memberId(),
        input.idempotencyKey(),
        new Purchase(input.orderId(), input.channel(), input.currency(), input.items()));
  }

  @MutationMapping
  TransactionReceipt redeemPoints(@Argument RedemptionInput input) {
    return core.redeem(
        input.memberId(),
        input.idempotencyKey(),
        new Redemption(input.points(), input.rewardCode()));
  }
}
