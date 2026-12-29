package com.pulseloyalty.notification.delivery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pulseloyalty.commons.messaging.NotificationTask;
import com.pulseloyalty.commons.messaging.NotificationTask.Channel;
import com.pulseloyalty.commons.messaging.NotificationTask.Template;
import com.pulseloyalty.notification.messaging.PermanentFailureException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class MessageRendererTest {

  private static final Map<String, String> PARAMETERS =
      Map.of(
          "firstName",
          "Ada",
          "tier",
          "GOLD",
          "points",
          "250",
          "promotion",
          "Summer",
          "reward",
          "GIFT-5");

  private final MessageRenderer renderer = new MessageRenderer();

  @ParameterizedTest
  @EnumSource(Template.class)
  void everyTemplateAddressesTheMember(Template template) {
    var message = renderer.render(task(template, PARAMETERS));

    assertThat(message.subject()).isNotBlank();
    assertThat(message.body()).contains("Ada");
  }

  @Test
  void missingParameterIsAPermanentFailure() {
    assertThatThrownBy(
            () -> renderer.render(task(Template.TIER_UPGRADED, Map.of("firstName", "Ada"))))
        .isInstanceOf(PermanentFailureException.class)
        .hasMessageContaining("tier");
  }

  @ParameterizedTest
  @CsvSource({"ada@example.com, a***@example.com", "+15551234567, ***"})
  void recipientsAreMaskedInLogs(String recipient, String masked) {
    assertThat(SimulatedGateway.mask(recipient)).isEqualTo(masked);
  }

  private static NotificationTask task(Template template, Map<String, String> parameters) {
    return new NotificationTask(
        UUID.randomUUID(),
        UUID.randomUUID(),
        Channel.EMAIL,
        template,
        "ada@example.com",
        parameters);
  }
}
