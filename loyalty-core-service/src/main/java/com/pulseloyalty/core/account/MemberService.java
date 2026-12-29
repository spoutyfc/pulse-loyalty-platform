package com.pulseloyalty.core.account;

import com.pulseloyalty.commons.messaging.NotificationTask.Template;
import com.pulseloyalty.core.outbox.Outbox;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MemberService {

  public record MemberView(Member member, LoyaltyAccount account) {}

  private final MemberRepository members;
  private final LoyaltyAccountRepository accounts;
  private final Outbox outbox;
  private final Clock clock;

  MemberService(
      MemberRepository members, LoyaltyAccountRepository accounts, Outbox outbox, Clock clock) {
    this.members = members;
    this.accounts = accounts;
    this.outbox = outbox;
    this.clock = clock;
  }

  @Transactional
  public MemberView enroll(String email, String firstName, String lastName) {
    String normalizedEmail = email.strip().toLowerCase(Locale.ROOT);
    if (members.existsByEmail(normalizedEmail)) {
      throw new EmailAlreadyEnrolledException();
    }
    Instant now = clock.instant();
    var member =
        new Member(UUID.randomUUID(), normalizedEmail, firstName.strip(), lastName.strip(), now);
    try {
      members.saveAndFlush(member);
    } catch (DataIntegrityViolationException e) {
      // Lost the race against a concurrent enrolment with the same address.
      throw new EmailAlreadyEnrolledException();
    }
    var account = accounts.save(LoyaltyAccount.open(member.getId(), now));
    outbox.notify(member, Template.WELCOME, Map.of());
    return new MemberView(member, account);
  }

  @Transactional(readOnly = true)
  public MemberView get(UUID memberId) {
    var member =
        members.findById(memberId).orElseThrow(() -> new MemberNotFoundException(memberId));
    var account =
        accounts.findById(memberId).orElseThrow(() -> new MemberNotFoundException(memberId));
    return new MemberView(member, account);
  }
}
