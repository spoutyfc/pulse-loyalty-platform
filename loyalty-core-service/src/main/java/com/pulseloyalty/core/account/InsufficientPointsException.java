package com.pulseloyalty.core.account;

public class InsufficientPointsException extends RuntimeException {

  private final long requested;
  private final long available;

  public InsufficientPointsException(long requested, long available) {
    super("Requested %d points but only %d are available".formatted(requested, available));
    this.requested = requested;
    this.available = available;
  }

  public long requested() {
    return requested;
  }

  public long available() {
    return available;
  }
}
