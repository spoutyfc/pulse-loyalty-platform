package com.pulseloyalty.bff;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pulse.bff")
public record BffProperties(URI coreUrl, URI promoUrl, int maxQueryDepth, int maxQueryComplexity) {}
