package com.pulseloyalty.core.account;

import java.util.UUID;

public class MemberNotFoundException extends RuntimeException {

  public MemberNotFoundException(UUID memberId) {
    super("Member %s does not exist".formatted(memberId));
  }
}
