--liquibase formatted sql
-- Employees, effective-dated memberships and scoped role grants (Backend.md §4.1-§4.3, invariants I5-I7).

--changeset identity:002-employee
CREATE TABLE employee (
  id           uuid PRIMARY KEY,
  org_id       uuid         NOT NULL,
  employee_no  varchar(40)  NOT NULL,
  idp_subject  varchar(200),
  email        varchar(320) NOT NULL,
  display_name varchar(200) NOT NULL,
  timezone     varchar(64)  NOT NULL DEFAULT 'UTC',
  status       varchar(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','LEAVER')),
  version      bigint       NOT NULL DEFAULT 0,
  created_at   timestamptz  NOT NULL DEFAULT now(),
  updated_at   timestamptz  NOT NULL DEFAULT now(),
  CONSTRAINT uq_employee_no UNIQUE (org_id, employee_no),
  CONSTRAINT uq_employee_email UNIQUE (org_id, email),
  CONSTRAINT uq_employee_idp_subject UNIQUE (idp_subject)
);
--rollback DROP TABLE employee;

--changeset identity:002-node-membership
CREATE TABLE node_membership (
  id           uuid PRIMARY KEY,
  org_id       uuid        NOT NULL,
  employee_id  uuid        NOT NULL REFERENCES employee (id),
  node_id      uuid        NOT NULL REFERENCES org_node (id),
  is_primary   boolean     NOT NULL DEFAULT true,
  project_role varchar(40),
  valid_from   date        NOT NULL,
  valid_to     date,
  version      bigint      NOT NULL DEFAULT 0,
  created_at   timestamptz NOT NULL DEFAULT now(),
  updated_at   timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT ck_membership_dates CHECK (valid_to IS NULL OR valid_to >= valid_from)
);
CREATE INDEX ix_membership_node ON node_membership (node_id) WHERE valid_to IS NULL;
-- I5: exactly one active primary membership per employee.
CREATE UNIQUE INDEX uq_membership_one_active_primary
  ON node_membership (employee_id) WHERE is_primary AND valid_to IS NULL;
--rollback DROP TABLE node_membership;

--changeset identity:002-role-and-assignment
CREATE TABLE role (
  code                varchar(30) PRIMARY KEY,
  allowed_scope_types varchar(60) NOT NULL
);
CREATE TABLE role_assignment (
  id            uuid PRIMARY KEY,
  org_id        uuid        NOT NULL,
  employee_id   uuid        NOT NULL REFERENCES employee (id),
  role_code     varchar(30) NOT NULL REFERENCES role (code),
  scope_node_id uuid        NOT NULL REFERENCES org_node (id),
  source        varchar(10) NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL','DERIVED')),
  granted_by    uuid,
  expires_at    timestamptz,
  revoked_at    timestamptz,
  version       bigint      NOT NULL DEFAULT 0,
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now()
);
-- I7: grants are never self-granted.
ALTER TABLE role_assignment
  ADD CONSTRAINT ck_no_self_grant CHECK (granted_by IS NULL OR granted_by <> employee_id);
CREATE UNIQUE INDEX uq_role_assignment_active
  ON role_assignment (employee_id, role_code, scope_node_id) WHERE revoked_at IS NULL;
CREATE INDEX ix_role_assignment_employee ON role_assignment (employee_id) WHERE revoked_at IS NULL;
--rollback DROP TABLE role_assignment; DROP TABLE role;

--changeset identity:002-grant-derivation-rule
-- Project role -> access grant rules (e.g. DELIVERY_MANAGER on an Account => MANAGER@Account). Evaluated later (P1.3 option).
CREATE TABLE grant_derivation_rule (
  id           uuid PRIMARY KEY,
  org_id       uuid        NOT NULL,
  project_role varchar(40) NOT NULL,
  node_type    varchar(10) NOT NULL,
  role_code    varchar(30) NOT NULL REFERENCES role (code),
  active       boolean     NOT NULL DEFAULT true,
  version      bigint      NOT NULL DEFAULT 0,
  created_at   timestamptz NOT NULL DEFAULT now(),
  updated_at   timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT uq_derivation_rule UNIQUE (org_id, project_role, node_type)
);
--rollback DROP TABLE grant_derivation_rule;
