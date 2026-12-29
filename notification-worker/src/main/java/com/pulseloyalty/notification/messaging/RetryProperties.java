package com.pulseloyalty.notification.messaging;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pulse.retry")
public record RetryProperties(List<Duration> delays) {}
