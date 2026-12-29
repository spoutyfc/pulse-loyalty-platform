package com.pulseloyalty.core.transaction;

public class DuplicateOrderException extends RuntimeException {

  public DuplicateOrderException(String orderId) {
    super("Order %s has already earned points".formatted(orderId));
  }
}
