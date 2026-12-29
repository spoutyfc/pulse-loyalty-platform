package com.pulseloyalty.core.account;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

  boolean existsByEntryTypeAndSourceRef(EntryType entryType, String sourceRef);

  List<LedgerEntry> findByMemberIdAndLedgerVersionLessThanOrderByLedgerVersionDesc(
      UUID memberId, long beforeVersion, Limit limit);
}
