package com.pulseloyalty.core.balance;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * @param emulatorHost host:port of the Spanner emulator; empty when using Google Cloud
 */
@ConfigurationProperties("pulse.spanner")
public record SpannerProperties(
    String projectId,
    String instanceId,
    String databaseId,
    String emulatorHost,
    Duration readTimeout) {

  boolean usesEmulator() {
    return StringUtils.hasText(emulatorHost);
  }
}
