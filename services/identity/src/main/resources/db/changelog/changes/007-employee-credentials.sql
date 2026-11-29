--liquibase formatted sql

--changeset identity:007-employee-credentials
-- Email + password sign-in on identity-service's own login page (ADR-005, amended). One credential per employee;
-- only a slow, salted hash is stored (DelegatingPasswordEncoder, bcrypt by default). Lockout counters live here
-- so repeated wrong passwords lock the account for a while instead of allowing unlimited guessing.
CREATE TABLE employee_credential (
  employee_id         uuid         PRIMARY KEY REFERENCES employee (id) ON DELETE CASCADE,
  org_id              uuid         NOT NULL,
  password_hash       varchar(200) NOT NULL,
  failed_attempts     integer      NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
  locked_until        timestamptz,
  password_changed_at timestamptz  NOT NULL,
  created_at          timestamptz  NOT NULL DEFAULT now(),
  updated_at          timestamptz  NOT NULL DEFAULT now()
);
--rollback DROP TABLE employee_credential;
