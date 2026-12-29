package com.pulseloyalty.bff.graphql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pulseloyalty.bff.BffProperties;
import com.pulseloyalty.bff.client.CoreClient;
import com.pulseloyalty.bff.client.CoreClient.Balance;
import com.pulseloyalty.bff.client.CoreClient.Member;
import com.pulseloyalty.bff.client.CoreClient.Purchase;
import com.pulseloyalty.bff.client.CoreClient.TransactionReceipt;
import com.pulseloyalty.bff.client.DownstreamRejectedException;
import com.pulseloyalty.bff.client.DownstreamUnavailableException;
import com.pulseloyalty.bff.client.PromotionClient;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.graphql.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@GraphQlTest(MemberGraphQlController.class)
@Import({GraphQlConfiguration.class, DownstreamExceptionResolver.class})
@EnableConfigurationProperties(BffProperties.class)
class MemberGraphQlControllerTest {

  private static final UUID ID = UUID.fromString("5f0c7f3e-6a55-4f0c-9d1b-0d6f3c1f2a10");
  private static final Member ADA =
      new Member(ID, "ada@example.com", "Ada", "Lovelace", "GOLD", Instant.EPOCH);

  @Autowired private GraphQlTester graphQl;
  @MockitoBean private CoreClient core;
  @MockitoBean private PromotionClient promotions;

  @Test
  void aggregatesProfileBalanceAndPromotionsForTheMembersTier() {
    when(core.member(ID)).thenReturn(ADA);
    when(core.balance(ID))
        .thenReturn(new Balance(3_000_000_000L, 4_000_000_000L, 7, Instant.EPOCH));
    when(promotions.active("GOLD"))
        .thenReturn(
            List.of(new PromotionClient.Promotion("P1", "Promo", "Details", Instant.EPOCH)));

    var response =
        graphQl
            .document(
                """
                query ($id: UUID!) {
                  member(id: $id) {
                    firstName enrolledAt
                    balance { points ledgerVersion }
                    activePromotions { code }
                  }
                }
                """)
            .variable("id", ID)
            .execute();

    response.path("member.firstName").entity(String.class).isEqualTo("Ada");
    response.path("member.enrolledAt").entity(String.class).isEqualTo("1970-01-01T00:00:00Z");
    response.path("member.balance.points").entity(Long.class).isEqualTo(3_000_000_000L);
    response.path("member.activePromotions[0].code").entity(String.class).isEqualTo("P1");
  }

  @Test
  void fetchesOnlyWhatTheClientSelects() {
    when(core.member(ID)).thenReturn(ADA);

    graphQl
        .document("{ member(id: \"%s\") { firstName } }".formatted(ID))
        .execute()
        .path("member.firstName")
        .hasValue();

    verifyNoInteractions(promotions);
  }

  @Test
  void aFailingServiceCostsOneFieldNotTheResponse() {
    when(core.member(ID)).thenReturn(ADA);
    when(promotions.active(any()))
        .thenThrow(new DownstreamUnavailableException("promo-engine-service", null));

    graphQl
        .document("{ member(id: \"%s\") { firstName activePromotions { code } } }".formatted(ID))
        .execute()
        .errors()
        .satisfy(
            errors -> {
              assertThat(errors).hasSize(1);
              assertThat(errors.getFirst().getPath()).isEqualTo("member.activePromotions");
              assertThat(errors.getFirst().getExtensions())
                  .containsEntry("code", "SERVICE_UNAVAILABLE");
            })
        .path("member.firstName")
        .entity(String.class)
        .isEqualTo("Ada")
        .path("member.activePromotions")
        .valueIsNull();
  }

  @Test
  void unknownMemberIsNotFound() {
    when(core.member(ID))
        .thenThrow(new DownstreamRejectedException(404, "MEMBER_NOT_FOUND", "No such member"));

    graphQl
        .document("{ member(id: \"%s\") { firstName } }".formatted(ID))
        .execute()
        .errors()
        .satisfy(
            errors -> assertThat(errors.getFirst().getErrorType()).isEqualTo(ErrorType.NOT_FOUND));
  }

  @Test
  void purchaseMutationForwardsTheIdempotencyKey() {
    when(core.purchase(any(), any(), any()))
        .thenReturn(
            new TransactionReceipt(UUID.randomUUID(), "EARN", 39, 39, 1, "BRONZE", Instant.EPOCH));

    graphQl
        .document(
            """
            mutation {
              recordPurchase(input: {
                memberId: "%s", idempotencyKey: "key-1", orderId: "order-1", channel: WEB,
                items: [{ sku: "SKU-1", quantity: 2, unitPriceCents: 1999 }]
              }) { points tier }
            }
            """
                .formatted(ID))
        .execute()
        .path("recordPurchase.points")
        .entity(Long.class)
        .isEqualTo(39L);

    verify(core)
        .purchase(
            eq(ID),
            eq("key-1"),
            eq(
                new Purchase(
                    "order-1", "WEB", "USD", List.of(new Purchase.Item("SKU-1", 2, 1_999)))));
  }

  @Test
  void expensiveQueriesAreRejectedBeforeExecution() {
    var fields = new StringBuilder();
    for (int i = 0; i < 60; i++) {
      fields.append("m%d: member(id: \"%s\") { firstName } ".formatted(i, ID));
    }

    graphQl
        .document("{ " + fields + " }")
        .execute()
        .errors()
        .satisfy(
            errors -> assertThat(errors.getFirst().getMessage()).contains("complexity exceeded"));
    verifyNoInteractions(core);
  }
}
