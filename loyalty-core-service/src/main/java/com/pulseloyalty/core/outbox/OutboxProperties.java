package com.pulseloyalty.core.outbox;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pulse.outbox")
public record OutboxProperties(Duration pollInterval, int batchSize, Duration sendTimeout) {}
