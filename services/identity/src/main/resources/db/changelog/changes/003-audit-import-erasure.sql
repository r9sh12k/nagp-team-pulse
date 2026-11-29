--liquibase formatted sql

--changeset identity:003-audit-event
-- Every mutation of hierarchy, employees and grants is audited (I7); retained 2 years.
CREATE TABLE audit_event (
  id          uuid PRIMARY KEY,
  org_id      uuid         NOT NULL,
  actor_id    uuid,
  action      varchar(60)  NOT NULL,
  target_type varchar(40)  NOT NULL,
  target_id   uuid         NOT NULL,
  details     jsonb,
  version     bigint       NOT NULL DEFAULT 0,
  created_at  timestamptz  NOT NULL DEFAULT now(),
  updated_at  timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX ix_audit_event_created ON audit_event (org_id, created_at DESC, id DESC);
CREATE INDEX ix_audit_event_actor ON audit_event (actor_id, created_at DESC);
--rollback DROP TABLE audit_event;

--changeset identity:003-employee-import-job
-- HRIS CSV import (P1.2): validate -> upsert by employee_no -> row-level report.
CREATE TABLE employee_import_job (
  id             uuid PRIMARY KEY,
  org_id         uuid        NOT NULL,
  requested_by   uuid        NOT NULL,
  status         varchar(12) NOT NULL CHECK (status IN ('PENDING','RUNNING','COMPLETED','FAILED')),
  total_rows     int         NOT NULL DEFAULT 0,
  imported_rows  int         NOT NULL DEFAULT 0,
  failed_rows    int         NOT NULL DEFAULT 0,
  errors         jsonb,
  csv_content    text,
  finished_at    timestamptz,
  version        bigint      NOT NULL DEFAULT 0,
  created_at     timestamptz NOT NULL DEFAULT now(),
  updated_at     timestamptz NOT NULL DEFAULT now()
);
--rollback DROP TABLE employee_import_job;

--changeset identity:003-erasure-tracker
-- Erasure saga tracker (ADR-030): one row per (employee, service) confirmation.
CREATE TABLE erasure_request (
  employee_id  uuid PRIMARY KEY,
  org_id       uuid        NOT NULL,
  requested_at timestamptz NOT NULL DEFAULT now(),
  completed_at timestamptz
);
CREATE TABLE erasure_confirmation (
  employee_id  uuid        NOT NULL REFERENCES erasure_request (employee_id),
  service      varchar(60) NOT NULL,
  confirmed_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (employee_id, service)
);
--rollback DROP TABLE erasure_confirmation; DROP TABLE erasure_request;
