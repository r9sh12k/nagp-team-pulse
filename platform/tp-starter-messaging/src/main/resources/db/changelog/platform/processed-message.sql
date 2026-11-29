--liquibase formatted sql
-- Consumer-side de-duplication (Backend.md §7.1). Include from a consumer's changelog:
--   - include: { file: classpath:db/changelog/platform/processed-message.sql }

--changeset platform:processed-message-001
CREATE TABLE processed_message (
  event_id     uuid         NOT NULL,
  consumer     varchar(120) NOT NULL,
  processed_at timestamptz  NOT NULL DEFAULT now(),
  PRIMARY KEY (event_id, consumer)
);
CREATE INDEX ix_processed_message_at ON processed_message (processed_at);
--rollback DROP TABLE processed_message;
