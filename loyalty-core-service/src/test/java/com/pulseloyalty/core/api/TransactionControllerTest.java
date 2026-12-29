package com.pulseloyalty.core.api;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pulseloyalty.core.account.EntryType;
import com.pulseloyalty.core.account.InsufficientPointsException;
import com.pulseloyalty.core.account.Tier;
import com.pulseloyalty.core.idempotency.IdempotencyGuard.Outcome;
import com.pulseloyalty.core.idempotency.IdempotencyKeyReusedException;
import com.pulseloyalty.core.transaction.TransactionReceipt;
import com.pulseloyalty.core.transaction.TransactionService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(TransactionController.class)
@ContextConfiguration(classes = {TransactionController.class, ApiExceptionHandler.class})
class TransactionControllerTest {

  private static final UUID MEMBER = UUID.randomUUID();
  private static final String VALID_PURCHASE =
      """
      {"orderId":"order-1","channel":"WEB","currency":"USD",
       "items":[{"sku":"SKU-1","quantity":2,"unitPriceCents":1999}]}
      """;

  @Autowired private MockMvc mvc;
  @MockitoBean private TransactionService transactions;

  @Test
  void newPurchaseReturns201() throws Exception {
    when(transactions.recordPurchase(eq(MEMBER), eq("key-1"), any()))
        .thenReturn(new Outcome<>(receipt(), false));

    mvc.perform(purchase(VALID_PURCHASE).header("Idempotency-Key", "key-1"))
        .andExpect(status().isCreated())
        .andExpect(header().string("Idempotency-Replayed", "false"))
        .andExpect(jsonPath("$.points").value(39));
  }

  @Test
  void replayedPurchaseReturns200() throws Exception {
    when(transactions.recordPurchase(any(), any(), any()))
        .thenReturn(new Outcome<>(receipt(), true));

    mvc.perform(purchase(VALID_PURCHASE).header("Idempotency-Key", "key-1"))
        .andExpect(status().isOk())
        .andExpect(header().string("Idempotency-Replayed", "true"));
  }

  @Test
  void idempotencyKeyIsRequired() throws Exception {
    mvc.perform(purchase(VALID_PURCHASE)).andExpect(status().isBadRequest());

    verifyNoInteractions(transactions);
  }

  @Test
  void invalidFieldsAreListed() throws Exception {
    String body =
        """
        {"orderId":"","channel":"WEB","currency":"USD",
         "items":[{"sku":"SKU-1","quantity":0,"unitPriceCents":1999}]}
        """;

    mvc.perform(purchase(body).header("Idempotency-Key", "key-1"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[*].field", hasItem("orderId")))
        .andExpect(jsonPath("$.errors[*].field", hasItem("items[0].quantity")));
  }

  @Test
  void insufficientPointsIsAConflictWithTheAvailableBalance() throws Exception {
    when(transactions.redeem(any(), any(), any()))
        .thenThrow(new InsufficientPointsException(500, 20));

    mvc.perform(redemption())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INSUFFICIENT_POINTS"))
        .andExpect(jsonPath("$.available").value(20));
  }

  @Test
  void reusedKeyIsUnprocessable() throws Exception {
    when(transactions.redeem(any(), any(), any())).thenThrow(new IdempotencyKeyReusedException());

    mvc.perform(redemption())
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
  }

  @Test
  void lockTimeoutAsksTheClientToRetry() throws Exception {
    when(transactions.redeem(any(), any(), any()))
        .thenThrow(new CannotAcquireLockException("timeout"));

    mvc.perform(redemption())
        .andExpect(status().isServiceUnavailable())
        .andExpect(header().string("Retry-After", "1"));
  }

  @Test
  void historyLimitIsBounded() throws Exception {
    mvc.perform(get("/api/v1/members/{id}/transactions?limit=101", MEMBER))
        .andExpect(status().isBadRequest());
  }

  private static MockHttpServletRequestBuilder purchase(String body) {
    return post("/api/v1/members/{id}/purchases", MEMBER)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static MockHttpServletRequestBuilder redemption() {
    return post("/api/v1/members/{id}/redemptions", MEMBER)
        .header("Idempotency-Key", "key-1")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"points\":500,\"rewardCode\":\"GIFT-5\"}");
  }

  private static TransactionReceipt receipt() {
    return new TransactionReceipt(
        UUID.randomUUID(), MEMBER, EntryType.EARN, 39, 39, 1, Tier.BRONZE, Instant.EPOCH);
  }
}
