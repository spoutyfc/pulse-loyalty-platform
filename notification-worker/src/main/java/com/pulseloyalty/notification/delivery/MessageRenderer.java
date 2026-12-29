package com.pulseloyalty.notification.delivery;

import com.pulseloyalty.commons.messaging.NotificationTask;
import com.pulseloyalty.notification.delivery.NotificationGateway.RenderedMessage;
import com.pulseloyalty.notification.messaging.PermanentFailureException;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
class MessageRenderer {

  RenderedMessage render(NotificationTask task) {
    Map<String, String> values = task.parameters();
    String name = require(values, "firstName");
    return switch (task.template()) {
      case WELCOME ->
          new RenderedMessage(
              "Welcome to PulseLoyalty, " + name,
              "Hi %s, you now earn one point for every dollar you spend.".formatted(name));
      case TIER_UPGRADED ->
          new RenderedMessage(
              "You reached " + require(values, "tier"),
              "Congratulations %s, you now earn points faster as a %s member."
                  .formatted(name, require(values, "tier")));
      case BONUS_AWARDED ->
          new RenderedMessage(
              "%s bonus points for you".formatted(require(values, "points")),
              "Hi %s, you earned %s bonus points: %s."
                  .formatted(name, require(values, "points"), require(values, "promotion")));
      case REDEMPTION_CONFIRMED ->
          new RenderedMessage(
              "Your reward is confirmed",
              "Hi %s, you redeemed %s points for %s."
                  .formatted(name, require(values, "points"), require(values, "reward")));
    };
  }

  private static String require(Map<String, String> values, String key) {
    String value = values.get(key);
    if (value == null) {
      throw new PermanentFailureException("Template parameter missing: " + key);
    }
    return value;
  }
}
