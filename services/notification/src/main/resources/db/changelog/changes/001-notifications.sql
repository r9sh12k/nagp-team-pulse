--liquibase formatted sql
-- notification_db (Backend.md §7.1). Inbox retained 90 days.

--changeset notification:001-recipients-and-preferences
CREATE TABLE recipient (
  id           uuid PRIMARY KEY,               -- = employee id
  org_id       uuid         NOT NULL,
  email        varchar(320) NOT NULL,
  display_name varchar(200) NOT NULL,
  timezone     varchar(64)  NOT NULL,
  home_path    text,
  version      bigint       NOT NULL DEFAULT 0,
  created_at   timestamptz  NOT NULL DEFAULT now(),
  updated_at   timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX ix_recipient_home_path ON recipient (home_path text_pattern_ops);

CREATE TABLE notification_preference (
  id             uuid PRIMARY KEY,             -- = employee id
  org_id         uuid         NOT NULL,
  email_enabled  boolean      NOT NULL DEFAULT true,
  quiet_start    time,
  quiet_end      time,
  email_opt_outs varchar(300) NOT NULL DEFAULT '',
  version        bigint       NOT NULL DEFAULT 0,
  created_at     timestamptz  NOT NULL DEFAULT now(),
  updated_at     timestamptz  NOT NULL DEFAULT now()
);
--rollback DROP TABLE notification_preference; DROP TABLE recipient;

--changeset notification:001-reminders
CREATE TABLE reminder_schedule (
  id             uuid PRIMARY KEY,             -- = habit id
  org_id         uuid        NOT NULL,
  employee_id    uuid        NOT NULL,
  activity_type  varchar(40) NOT NULL,
  reminder_time  time,
  timezone       varchar(64) NOT NULL,
  active         boolean     NOT NULL,
  source_version bigint      NOT NULL,
  version        bigint      NOT NULL DEFAULT 0,
  created_at     timestamptz NOT NULL DEFAULT now(),
  updated_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ix_reminder_schedule_due ON reminder_schedule (reminder_time) WHERE active;
CREATE INDEX ix_reminder_schedule_employee ON reminder_schedule (employee_id);

CREATE TABLE completion_marker (
  habit_id   uuid NOT NULL,
  local_date date NOT NULL,
  PRIMARY KEY (habit_id, local_date)
);
--rollback DROP TABLE completion_marker; DROP TABLE reminder_schedule;

--changeset notification:001-inbox-and-dispatch
CREATE TABLE notification (
  id            uuid PRIMARY KEY,
  org_id        uuid          NOT NULL,
  recipient_id  uuid          NOT NULL,
  type          varchar(30)   NOT NULL,
  reference_key varchar(200)  NOT NULL,
  title         varchar(200)  NOT NULL,
  body          varchar(1000) NOT NULL,
  read_at       timestamptz,
  version       bigint        NOT NULL DEFAULT 0,
  created_at    timestamptz   NOT NULL DEFAULT now(),
  updated_at    timestamptz   NOT NULL DEFAULT now(),
  CONSTRAINT uq_notification_reference UNIQUE (recipient_id, reference_key)
);
CREATE INDEX ix_notification_inbox ON notification (recipient_id, created_at DESC, id DESC);
CREATE INDEX ix_notification_created ON notification (created_at);

CREATE TABLE dispatch_job (
  id              uuid PRIMARY KEY,
  org_id          uuid        NOT NULL,
  notification_id uuid        NOT NULL REFERENCES notification (id) ON DELETE CASCADE,
  channel         varchar(10) NOT NULL CHECK (channel IN ('EMAIL')),
  status          varchar(12) NOT NULL CHECK (status IN ('PENDING','SENT','FAILED','SUPPRESSED')),
  attempts        int         NOT NULL DEFAULT 0,
  not_before      timestamptz NOT NULL,
  next_attempt_at timestamptz NOT NULL,
  last_error      text,
  sent_at         timestamptz
);
CREATE INDEX ix_dispatch_job_pending ON dispatch_job (next_attempt_at) WHERE status = 'PENDING';

CREATE TABLE email_suppression (
  email      varchar(320) PRIMARY KEY,
  reason     varchar(20)  NOT NULL,
  created_at timestamptz  NOT NULL DEFAULT now()
);
--rollback DROP TABLE email_suppression; DROP TABLE dispatch_job; DROP TABLE notification;
