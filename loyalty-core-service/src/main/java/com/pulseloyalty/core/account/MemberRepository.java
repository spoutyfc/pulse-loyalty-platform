package com.pulseloyalty.core.account;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, UUID> {

  boolean existsByEmail(String email);
}
