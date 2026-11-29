--liquibase formatted sql

--changeset habit:001-activity-type
CREATE TABLE activity_type (
  id            uuid PRIMARY KEY,
  org_id        uuid           NOT NULL,
  code          varchar(40)    NOT NULL,
  name          varchar(100)   NOT NULL,
  unit          varchar(20)    NOT NULL,
  max_per_event numeric(12, 2) NOT NULL CHECK (max_per_event > 0),
  max_per_day   numeric(12, 2) NOT NULL CHECK (max_per_day >= max_per_event),
  sensitive     boolean        NOT NULL DEFAULT false,
  active        boolean        NOT NULL DEFAULT true,
  version       bigint         NOT NULL DEFAULT 0,
  created_at    timestamptz    NOT NULL DEFAULT now(),
  updated_at    timestamptz    NOT NULL DEFAULT now(),
  CONSTRAINT uq_activity_type_code UNIQUE (org_id, code)
);
--rollback DROP TABLE activity_type;

--changeset habit:001-habit
CREATE TABLE habit (
  id            uuid PRIMARY KEY,
  org_id        uuid           NOT NULL,
  owner_id      uuid           NOT NULL,
  name          varchar(100)   NOT NULL,
  activity_type varchar(40)    NOT NULL,
  unit          varchar(20)    NOT NULL,
  target_value  numeric(12, 2) NOT NULL CHECK (target_value > 0),
  period        varchar(10)    NOT NULL CHECK (period IN ('DAILY','WEEKLY')),
  schedule_days varchar(80)    NOT NULL DEFAULT '',
  reminder_time time,
  timezone      varchar(64)    NOT NULL,
  status        varchar(10)    NOT NULL CHECK (status IN ('ACTIVE','PAUSED','ARCHIVED')),
  version       bigint         NOT NULL DEFAULT 0,
  created_at    timestamptz    NOT NULL DEFAULT now(),
  updated_at    timestamptz    NOT NULL DEFAULT now()
);
-- Owner-scoped listing in the stable sort order (P2.4 "supporting indexes").
CREATE INDEX ix_habit_owner_created ON habit (owner_id, created_at DESC, id DESC);
CREATE INDEX ix_habit_owner_type ON habit (owner_id, activity_type);
--rollback DROP TABLE habit;

--changeset habit:001-team-goal
CREATE TABLE team_goal (
  id            uuid PRIMARY KEY,
  org_id        uuid           NOT NULL,
  node_id       uuid           NOT NULL,
  node_path     text           NOT NULL,
  name          varchar(100)   NOT NULL,
  activity_type varchar(40)    NOT NULL,
  unit          varchar(20)    NOT NULL,
  target_value  numeric(12, 2) NOT NULL CHECK (target_value > 0),
  period        varchar(10)    NOT NULL CHECK (period IN ('DAILY','WEEKLY')),
  start_date    date           NOT NULL,
  end_date      date,
  status        varchar(10)    NOT NULL CHECK (status IN ('ACTIVE','ARCHIVED')),
  created_by    uuid           NOT NULL,
  version       bigint         NOT NULL DEFAULT 0,
  created_at    timestamptz    NOT NULL DEFAULT now(),
  updated_at    timestamptz    NOT NULL DEFAULT now(),
  CONSTRAINT ck_team_goal_dates CHECK (end_date IS NULL OR end_date >= start_date)
);
CREATE INDEX ix_team_goal_node ON team_goal (node_id);
CREATE INDEX ix_team_goal_path ON team_goal (node_path text_pattern_ops);

CREATE TABLE team_goal_participant (
  id          uuid PRIMARY KEY,
  org_id      uuid        NOT NULL,
  goal_id     uuid        NOT NULL REFERENCES team_goal (id) ON DELETE CASCADE,
  employee_id uuid        NOT NULL,
  version     bigint      NOT NULL DEFAULT 0,
  created_at  timestamptz NOT NULL DEFAULT now(),
  updated_at  timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT uq_team_goal_participant UNIQUE (goal_id, employee_id)
);
CREATE INDEX ix_team_goal_participant_employee ON team_goal_participant (employee_id);
--rollback DROP TABLE team_goal_participant; DROP TABLE team_goal;
