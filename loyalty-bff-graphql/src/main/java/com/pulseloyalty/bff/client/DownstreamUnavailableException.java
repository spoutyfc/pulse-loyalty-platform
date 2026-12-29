package com.pulseloyalty.bff.client;

/** A service failed, timed out or could not be reached. Worth retrying. */
public class DownstreamUnavailableException extends RuntimeException {

  public DownstreamUnavailableException(String service, Throwable cause) {
    super(service + " is unavailable", cause);
  }
}
