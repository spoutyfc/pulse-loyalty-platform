CREATE TABLE MemberBalance (
  MemberId STRING(36) NOT NULL,
  Tier STRING(20) NOT NULL,
  PointsBalance INT64 NOT NULL,
  LifetimePoints INT64 NOT NULL,
  LedgerVersion INT64 NOT NULL,
  ProjectedAt TIMESTAMP NOT NULL OPTIONS (allow_commit_timestamp = true)
) PRIMARY KEY (MemberId)
