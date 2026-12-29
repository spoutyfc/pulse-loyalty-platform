package com.pulseloyalty.core.transaction;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pulse.redemption")
public record RedemptionProperties(long fraudReviewThreshold) {}
