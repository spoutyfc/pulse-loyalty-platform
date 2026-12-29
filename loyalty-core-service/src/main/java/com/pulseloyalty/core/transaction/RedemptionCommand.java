package com.pulseloyalty.core.transaction;

public record RedemptionCommand(long points, String rewardCode) {}
