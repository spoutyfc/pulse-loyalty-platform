package com.pulseloyalty.core.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "member")
public class Member implements Persistable<UUID> {

  @Id
  @Column(name = "member_id")
  private UUID id;

  private String email;
  private String firstName;
  private String lastName;
  private Instant enrolledAt;

  @Transient private boolean isNew = true;

  protected Member() {}

  public Member(UUID id, String email, String firstName, String lastName, Instant enrolledAt) {
    this.id = id;
    this.email = email;
    this.firstName = firstName;
    this.lastName = lastName;
    this.enrolledAt = enrolledAt;
  }

  @Override
  public UUID getId() {
    return id;
  }

  /** Ids are assigned by the application, so Spring Data cannot infer newness from a null id. */
  @Override
  public boolean isNew() {
    return isNew;
  }

  @PostLoad
  @PostPersist
  void markPersisted() {
    isNew = false;
  }

  public String getEmail() {
    return email;
  }

  public String getFirstName() {
    return firstName;
  }

  public String getLastName() {
    return lastName;
  }

  public Instant getEnrolledAt() {
    return enrolledAt;
  }
}
