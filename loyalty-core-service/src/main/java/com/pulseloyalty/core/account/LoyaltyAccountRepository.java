package com.pulseloyalty.core.account;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface LoyaltyAccountRepository extends JpaRepository<LoyaltyAccount, UUID> {

  /** Locks the account row until commit, which serialises all point movements for a member. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from LoyaltyAccount a where a.memberId = :memberId")
  Optional<LoyaltyAccount> findForUpdate(UUID memberId);
}
