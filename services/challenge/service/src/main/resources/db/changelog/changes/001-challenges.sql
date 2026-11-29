--liquibase formatted sql
-- challenge_db (Backend.md §7.1).

--changeset challenge:001-challenge
CREATE TABLE challenge (
  id            uuid PRIMARY KEY,
  org_id        uuid           NOT NULL,
  name          varchar(120)   NOT NULL,
  description   varchar(2000),
  scope_node_id uuid           NOT NULL,
  scope_path    text           NOT NULL,
  team_level    varchar(10)    NOT NULL CHECK (team_level IN ('BU','ACCOUNT','PROJECT')),
  metric        varchar(20)    NOT NULL CHECK (metric IN ('SUM_QUANTITY','ACTIVE_DAYS','COUNT_EVENTS')),
  daily_cap     numeric(12, 2) CHECK (daily_cap IS NULL OR daily_cap > 0),
  goal_value    numeric(12, 2),
  start_date    date           NOT NULL,
  end_date      date           NOT NULL,
  min_team_size int            NOT NULL DEFAULT 5 CHECK (min_team_size >= 5),
  status        varchar(10)    NOT NULL CHECK (status IN ('DRAFT','PUBLISHED','ACTIVE','COMPLETED','CANCELLED')),
  created_by    uuid           NOT NULL,
  version       bigint         NOT NULL DEFAULT 0,
  created_at    timestamptz    NOT NULL DEFAULT now(),
  updated_at    timestamptz    NOT NULL DEFAULT now(),
  CONSTRAINT ck_challenge_window CHECK (end_date >= start_date)
);
CREATE INDEX ix_challenge_scope ON challenge (scope_path text_pattern_ops);
CREATE INDEX ix_challenge_status ON challenge (status) WHERE status IN ('PUBLISHED','ACTIVE');

CREATE TABLE challenge_activity_type (
  challenge_id  uuid        NOT NULL REFERENCES challenge (id) ON DELETE CASCADE,
  activity_type varchar(40) NOT NULL,
  PRIMARY KEY (challenge_id, activity_type)
);
--rollback DROP TABLE challenge_activity_type; DROP TABLE challenge;

--changeset challenge:001-enrollment
CREATE TABLE enrollment (
  id                 uuid PRIMARY KEY,
  org_id             uuid        NOT NULL,
  challenge_id       uuid        NOT NULL REFERENCES challenge (id),
  employee_id        uuid        NOT NULL,
  team_node_id       uuid        NOT NULL,
  team_node_path     text        NOT NULL,
  alias              varchar(40),
  leaderboard_opt_in boolean     NOT NULL DEFAULT false,
  status             varchar(10) NOT NULL CHECK (status IN ('ACTIVE','LEFT')),
  left_at            timestamptz,
  version            bigint      NOT NULL DEFAULT 0,
  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT ck_enrollment_alias CHECK (NOT leaderboard_opt_in OR alias IS NOT NULL)
);
CREATE UNIQUE INDEX uq_enrollment_active ON enrollment (challenge_id, employee_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_enrollment_team ON enrollment (challenge_id, team_node_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_enrollment_employee ON enrollment (employee_id);
--rollback DROP TABLE enrollment;

--changeset challenge:001-badges-and-results
CREATE TABLE badge_definition (
  id            uuid PRIMARY KEY,
  org_id        uuid           NOT NULL,
  code          varchar(40)    NOT NULL,
  name          varchar(80)    NOT NULL,
  description   varchar(500),
  rule_type     varchar(30)    NOT NULL,
  threshold     numeric(14, 2),
  activity_type varchar(40),
  active        boolean        NOT NULL DEFAULT true,
  version       bigint         NOT NULL DEFAULT 0,
  created_at    timestamptz    NOT NULL DEFAULT now(),
  updated_at    timestamptz    NOT NULL DEFAULT now(),
  CONSTRAINT uq_badge_definition_code UNIQUE (org_id, code)
);
CREATE TABLE badge_rule_version (
  org_id       uuid        NOT NULL,
  rule_version int         NOT NULL,
  rules        jsonb       NOT NULL,
  published_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (org_id, rule_version)
);
CREATE TABLE challenge_result (
  id           uuid PRIMARY KEY,
  org_id       uuid        NOT NULL,
  challenge_id uuid        NOT NULL UNIQUE REFERENCES challenge (id),
  standings    jsonb       NOT NULL,
  version      bigint      NOT NULL DEFAULT 0,
  created_at   timestamptz NOT NULL DEFAULT now(),
  updated_at   timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE activity_type_ref (
  org_id    uuid        NOT NULL,
  code      varchar(40) NOT NULL,
  sensitive boolean     NOT NULL,
  active    boolean     NOT NULL,
  PRIMARY KEY (org_id, code)
);
--rollback DROP TABLE activity_type_ref; DROP TABLE challenge_result; DROP TABLE badge_rule_version; DROP TABLE badge_definition;
