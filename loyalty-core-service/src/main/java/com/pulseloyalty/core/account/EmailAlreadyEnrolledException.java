package com.pulseloyalty.core.account;

public class EmailAlreadyEnrolledException extends RuntimeException {

  public EmailAlreadyEnrolledException() {
    super("A member with this email address is already enrolled");
  }
}
