--liquibase formatted sql
-- Shared outbox table shape (Backend.md §7.1, ADR-016). Include from a producer's changelog:
--   - include: { file: classpath:db/changelog/platform/outbox.sql }

--changeset platform:outbox-001
CREATE TABLE outbox (
  id              uuid PRIMARY KEY,           -- = eventId (UUIDv7)
  event_type      varchar(100) NOT NULL,      -- e.g. ActivityCompleted.v1
  aggregate_id    uuid         NOT NULL,
  payload         jsonb        NOT NULL,      -- full envelope
  occurred_at     timestamptz  NOT NULL,
  published_at    timestamptz,
  attempts        int          NOT NULL DEFAULT 0,
  next_attempt_at timestamptz  NOT NULL DEFAULT now(),
  last_error      text
);
CREATE INDEX ix_outbox_pending ON outbox (next_attempt_at) WHERE published_at IS NULL;
CREATE INDEX ix_outbox_published ON outbox (published_at) WHERE published_at IS NOT NULL;
--rollback DROP TABLE outbox;
