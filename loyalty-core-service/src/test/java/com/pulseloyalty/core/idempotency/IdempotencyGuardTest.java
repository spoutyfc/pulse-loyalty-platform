package com.pulseloyalty.core.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IdempotencyGuardTest {

  record Request(int amount) {}

  record Response(String id) {}

  private static final UUID MEMBER = UUID.randomUUID();

  @Mock private IdempotencyRepository records;
  private IdempotencyGuard guard;

  @BeforeEach
  void setUp() {
    guard = new IdempotencyGuard(records, new ObjectMapper(), Clock.systemUTC());
  }

  @Test
  void runsTheOperationOnceAndStoresItsResponse() {
    when(records.findById(any())).thenReturn(Optional.empty());

    var outcome = guard.once(MEMBER, "k", new Request(1), Response.class, () -> new Response("a"));

    assertThat(outcome.value()).isEqualTo(new Response("a"));
    assertThat(outcome.replayed()).isFalse();
    verify(records).save(any());
  }

  @Test
  void replaysTheStoredResponseForTheSameRequest() {
    storeResponseFor(new Request(1), new Response("first"));

    var outcome =
        guard.once(MEMBER, "k", new Request(1), Response.class, () -> new Response("second"));

    assertThat(outcome.value()).isEqualTo(new Response("first"));
    assertThat(outcome.replayed()).isTrue();
  }

  @Test
  void rejectsAKeyThatWasUsedForADifferentRequest() {
    storeResponseFor(new Request(1), new Response("first"));

    assertThatThrownBy(
            () ->
                guard.once(
                    MEMBER, "k", new Request(2), Response.class, () -> new Response("second")))
        .isInstanceOf(IdempotencyKeyReusedException.class);
  }

  @Test
  void storesNothingWhenTheOperationFails() {
    when(records.findById(any())).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                guard.once(
                    MEMBER,
                    "k",
                    new Request(1),
                    Response.class,
                    () -> {
                      throw new IllegalStateException("boom");
                    }))
        .hasMessage("boom");
    verify(records, never()).save(any());
  }

  private void storeResponseFor(Request request, Response response) {
    when(records.findById(any())).thenReturn(Optional.empty());
    guard.once(MEMBER, "k", request, Response.class, () -> response);
    var saved = ArgumentCaptor.forClass(IdempotencyRecord.class);
    verify(records).save(saved.capture());
    when(records.findById(any())).thenReturn(Optional.of(saved.getValue()));
  }
}
