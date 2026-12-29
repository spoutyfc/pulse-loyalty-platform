package com.pulseloyalty.bff.client;

/** A service understood the request and refused it. {@code code} is its problem code. */
public class DownstreamRejectedException extends RuntimeException {

  private final int status;
  private final String code;

  public DownstreamRejectedException(int status, String code, String detail) {
    super(detail);
    this.status = status;
    this.code = code;
  }

  public int status() {
    return status;
  }

  public String code() {
    return code;
  }
}
