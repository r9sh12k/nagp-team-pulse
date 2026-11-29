--liquibase formatted sql
-- Shared table shape for Idempotency-Key handling (ADR-029). Include from a service changelog:
--   - include: { file: classpath:db/changelog/platform/idempotency-key.sql }

--changeset platform:idempotency-key-001
CREATE TABLE idempotency_key (
  scope           varchar(60)  NOT NULL,
  principal_id    uuid         NOT NULL,
  idem_key        varchar(100) NOT NULL,
  request_hash    char(64)     NOT NULL,
  response_status int,
  response_body   text,
  created_at      timestamptz  NOT NULL DEFAULT now(),
  PRIMARY KEY (scope, principal_id, idem_key)
);
CREATE INDEX ix_idempotency_key_created ON idempotency_key (created_at);
--rollback DROP TABLE idempotency_key;
