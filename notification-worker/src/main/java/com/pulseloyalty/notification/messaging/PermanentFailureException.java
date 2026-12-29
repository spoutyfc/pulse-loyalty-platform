package com.pulseloyalty.notification.messaging;

/** A failure that retrying cannot fix. The task goes straight to its dead-letter queue. */
public class PermanentFailureException extends RuntimeException {

  public PermanentFailureException(String message) {
    super(message);
  }

  public PermanentFailureException(String message, Throwable cause) {
    super(message, cause);
  }
}
