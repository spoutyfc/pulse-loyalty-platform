package com.pulseloyalty.core.account;

import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

  boolean existsByEntryTypeAndSourceRef(EntryType entryType, String sourceRef);

  Slice<LedgerEntry> findByMemberIdAndLedgerVersionLessThanOrderByLedgerVersionDesc(
      UUID memberId, long beforeVersion, Pageable page);
}
