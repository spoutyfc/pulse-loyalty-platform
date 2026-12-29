CREATE TABLE member (
    member_id    RAW(16)                     NOT NULL,
    email        VARCHAR2(254 CHAR)          NOT NULL,
    first_name   VARCHAR2(100 CHAR)          NOT NULL,
    last_name    VARCHAR2(100 CHAR)          NOT NULL,
    enrolled_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_member PRIMARY KEY (member_id),
    CONSTRAINT uq_member_email UNIQUE (email)
);

-- One row per member. This row is the lock that serialises all writes for the member, and the
-- check constraint is the last line of defence against an overdraft.
CREATE TABLE loyalty_account (
    member_id        RAW(16)                     NOT NULL,
    tier             VARCHAR2(20 CHAR)           NOT NULL,
    points_balance   NUMBER(19)                  NOT NULL,
    lifetime_points  NUMBER(19)                  NOT NULL,
    ledger_version   NUMBER(19)                  NOT NULL,
    updated_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_loyalty_account PRIMARY KEY (member_id),
    CONSTRAINT fk_account_member FOREIGN KEY (member_id) REFERENCES member (member_id),
    CONSTRAINT ck_account_balance CHECK (points_balance >= 0),
    CONSTRAINT ck_account_tier CHECK (tier IN ('BRONZE', 'SILVER', 'GOLD', 'PLATINUM'))
);

CREATE TABLE ledger_entry (
    entry_id        RAW(16)                     NOT NULL,
    member_id       RAW(16)                     NOT NULL,
    ledger_version  NUMBER(19)                  NOT NULL,
    entry_type      VARCHAR2(20 CHAR)           NOT NULL,
    points          NUMBER(19)                  NOT NULL,
    balance_after   NUMBER(19)                  NOT NULL,
    source_ref      VARCHAR2(200 CHAR)          NOT NULL,
    description     VARCHAR2(200 CHAR)          NOT NULL,
    occurred_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_ledger_entry PRIMARY KEY (entry_id),
    CONSTRAINT fk_ledger_account FOREIGN KEY (member_id) REFERENCES loyalty_account (member_id),
    CONSTRAINT uq_ledger_version UNIQUE (member_id, ledger_version),
    -- An order earns once and a promotion pays out once per order, whatever the caller retries.
    CONSTRAINT uq_ledger_source UNIQUE (entry_type, source_ref),
    CONSTRAINT ck_ledger_type CHECK (entry_type IN ('EARN', 'BONUS', 'BURN')),
    CONSTRAINT ck_ledger_sign CHECK (
        (entry_type = 'BURN' AND points < 0) OR (entry_type <> 'BURN' AND points >= 0))
);

CREATE OR REPLACE TRIGGER trg_ledger_immutable
    BEFORE UPDATE OR DELETE ON ledger_entry
BEGIN
    RAISE_APPLICATION_ERROR(-20001, 'ledger_entry is append-only; post a correcting entry instead');
END;
/

CREATE TABLE idempotency_record (
    member_id        RAW(16)                     NOT NULL,
    idempotency_key  VARCHAR2(100 CHAR)          NOT NULL,
    request_hash     VARCHAR2(64 CHAR)           NOT NULL,
    response_body    CLOB                        NOT NULL,
    created_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_idempotency_record PRIMARY KEY (member_id, idempotency_key),
    CONSTRAINT ck_idempotency_json CHECK (response_body IS JSON)
);
CREATE INDEX ix_idempotency_created ON idempotency_record (created_at);

-- ORDER keeps ids monotonic across RAC nodes; the relay publishes in id order.
CREATE SEQUENCE outbox_seq START WITH 1 INCREMENT BY 1 ORDER;

CREATE TABLE outbox_message (
    outbox_id     NUMBER(19)                  NOT NULL,
    event_id      RAW(16)                     NOT NULL,
    transport     VARCHAR2(20 CHAR)           NOT NULL,
    destination   VARCHAR2(200 CHAR)          NOT NULL,
    message_key   VARCHAR2(200 CHAR)          NOT NULL,
    payload       CLOB                        NOT NULL,
    traceparent   VARCHAR2(55 CHAR),
    created_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    published_at  TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT pk_outbox_message PRIMARY KEY (outbox_id),
    CONSTRAINT ck_outbox_transport CHECK (transport IN ('KAFKA', 'RABBITMQ')),
    CONSTRAINT ck_outbox_json CHECK (payload IS JSON)
);
-- Oracle does not index rows whose key columns are all NULL, so this holds only pending messages.
CREATE INDEX ix_outbox_pending ON outbox_message (
    CASE WHEN published_at IS NULL THEN transport END,
    CASE WHEN published_at IS NULL THEN outbox_id END
);
CREATE INDEX ix_outbox_published ON outbox_message (published_at);

-- The instance holding the row lock is the only active relay for that transport.
CREATE TABLE outbox_lease (
    transport VARCHAR2(20 CHAR) NOT NULL,
    CONSTRAINT pk_outbox_lease PRIMARY KEY (transport)
);
INSERT INTO outbox_lease (transport) VALUES ('KAFKA');
INSERT INTO outbox_lease (transport) VALUES ('RABBITMQ');
