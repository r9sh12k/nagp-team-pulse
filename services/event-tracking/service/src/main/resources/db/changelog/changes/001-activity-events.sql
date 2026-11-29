--liquibase formatted sql
-- tracking_db (Backend.md §7.1). activity_event is partitioned monthly by local_date; partitions older
-- than 13 months are dropped (ADR-030). On RDS, pg_partman takes over partition creation/retention
-- (changeset 002, skipped where the extension is unavailable, e.g. plain postgres:18 locally).

--changeset tracking:001-activity-event
CREATE TABLE activity_event (
  id            uuid           NOT NULL,
  org_id        uuid           NOT NULL,
  employee_id   uuid           NOT NULL,
  habit_id      uuid,
  team_goal_id  uuid,
  activity_type varchar(40)    NOT NULL,
  sensitive     boolean        NOT NULL DEFAULT false,
  quantity      numeric(12, 2) NOT NULL CHECK (quantity > 0),
  unit          varchar(20)    NOT NULL,
  occurred_at   timestamptz    NOT NULL,
  local_date    date           NOT NULL,
  timezone      varchar(64)    NOT NULL,
  org_path      text,
  target_value  numeric(12, 2),
  target_period varchar(10),
  source        varchar(12)    NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL','INTEGRATION')),
  status        varchar(10)    NOT NULL DEFAULT 'COMPLETED' CHECK (status IN ('COMPLETED','RETRACTED')),
  retracted_at  timestamptz,
  version       bigint         NOT NULL DEFAULT 0,
  created_at    timestamptz    NOT NULL DEFAULT now(),
  updated_at    timestamptz    NOT NULL DEFAULT now(),
  -- the partition key must be part of the primary key
  PRIMARY KEY (id, local_date),
  CONSTRAINT ck_activity_target CHECK ((habit_id IS NULL) <> (team_goal_id IS NULL))
) PARTITION BY RANGE (local_date);
CREATE INDEX ix_activity_employee_created ON activity_event (employee_id, created_at DESC, id DESC);
CREATE INDEX ix_activity_employee_day ON activity_event (employee_id, local_date, activity_type);
CREATE INDEX ix_activity_reporting ON activity_event (org_id, local_date) WHERE status = 'COMPLETED' AND NOT sensitive;
CREATE TABLE activity_event_default PARTITION OF activity_event DEFAULT;
CREATE TABLE activity_event_y2026m01 PARTITION OF activity_event FOR VALUES FROM ('2026-01-01') TO ('2026-02-01');
CREATE TABLE activity_event_y2026m02 PARTITION OF activity_event FOR VALUES FROM ('2026-02-01') TO ('2026-03-01');
CREATE TABLE activity_event_y2026m03 PARTITION OF activity_event FOR VALUES FROM ('2026-03-01') TO ('2026-04-01');
CREATE TABLE activity_event_y2026m04 PARTITION OF activity_event FOR VALUES FROM ('2026-04-01') TO ('2026-05-01');
CREATE TABLE activity_event_y2026m05 PARTITION OF activity_event FOR VALUES FROM ('2026-05-01') TO ('2026-06-01');
CREATE TABLE activity_event_y2026m06 PARTITION OF activity_event FOR VALUES FROM ('2026-06-01') TO ('2026-07-01');
CREATE TABLE activity_event_y2026m07 PARTITION OF activity_event FOR VALUES FROM ('2026-07-01') TO ('2026-08-01');
CREATE TABLE activity_event_y2026m08 PARTITION OF activity_event FOR VALUES FROM ('2026-08-01') TO ('2026-09-01');
CREATE TABLE activity_event_y2026m09 PARTITION OF activity_event FOR VALUES FROM ('2026-09-01') TO ('2026-10-01');
CREATE TABLE activity_event_y2026m10 PARTITION OF activity_event FOR VALUES FROM ('2026-10-01') TO ('2026-11-01');
CREATE TABLE activity_event_y2026m11 PARTITION OF activity_event FOR VALUES FROM ('2026-11-01') TO ('2026-12-01');
CREATE TABLE activity_event_y2026m12 PARTITION OF activity_event FOR VALUES FROM ('2026-12-01') TO ('2027-01-01');
CREATE TABLE activity_event_y2027m01 PARTITION OF activity_event FOR VALUES FROM ('2027-01-01') TO ('2027-02-01');
CREATE TABLE activity_event_y2027m02 PARTITION OF activity_event FOR VALUES FROM ('2027-02-01') TO ('2027-03-01');
CREATE TABLE activity_event_y2027m03 PARTITION OF activity_event FOR VALUES FROM ('2027-03-01') TO ('2027-04-01');
CREATE TABLE activity_event_y2027m04 PARTITION OF activity_event FOR VALUES FROM ('2027-04-01') TO ('2027-05-01');
CREATE TABLE activity_event_y2027m05 PARTITION OF activity_event FOR VALUES FROM ('2027-05-01') TO ('2027-06-01');
CREATE TABLE activity_event_y2027m06 PARTITION OF activity_event FOR VALUES FROM ('2027-06-01') TO ('2027-07-01');
CREATE TABLE activity_event_y2027m07 PARTITION OF activity_event FOR VALUES FROM ('2027-07-01') TO ('2027-08-01');
CREATE TABLE activity_event_y2027m08 PARTITION OF activity_event FOR VALUES FROM ('2027-08-01') TO ('2027-09-01');
CREATE TABLE activity_event_y2027m09 PARTITION OF activity_event FOR VALUES FROM ('2027-09-01') TO ('2027-10-01');
CREATE TABLE activity_event_y2027m10 PARTITION OF activity_event FOR VALUES FROM ('2027-10-01') TO ('2027-11-01');
CREATE TABLE activity_event_y2027m11 PARTITION OF activity_event FOR VALUES FROM ('2027-11-01') TO ('2027-12-01');
CREATE TABLE activity_event_y2027m12 PARTITION OF activity_event FOR VALUES FROM ('2027-12-01') TO ('2028-01-01');
--rollback DROP TABLE activity_event_y2026m01; DROP TABLE activity_event_y2026m02; DROP TABLE activity_event_y2026m03; DROP TABLE activity_event_y2026m04; DROP TABLE activity_event_y2026m05; DROP TABLE activity_event_y2026m06; DROP TABLE activity_event_y2026m07; DROP TABLE activity_event_y2026m08; DROP TABLE activity_event_y2026m09; DROP TABLE activity_event_y2026m10; DROP TABLE activity_event_y2026m11; DROP TABLE activity_event_y2026m12; DROP TABLE activity_event_y2027m01; DROP TABLE activity_event_y2027m02; DROP TABLE activity_event_y2027m03; DROP TABLE activity_event_y2027m04; DROP TABLE activity_event_y2027m05; DROP TABLE activity_event_y2027m06; DROP TABLE activity_event_y2027m07; DROP TABLE activity_event_y2027m08; DROP TABLE activity_event_y2027m09; DROP TABLE activity_event_y2027m10; DROP TABLE activity_event_y2027m11; DROP TABLE activity_event_y2027m12; DROP TABLE activity_event_default; DROP TABLE activity_event;

--changeset tracking:002-pg-partman runOnChange:false
--preconditions onFail:MARK_RAN
--precondition-sql-check expectedResult:1 SELECT count(*) FROM pg_available_extensions WHERE name = 'pg_partman'
CREATE SCHEMA IF NOT EXISTS partman;
CREATE EXTENSION IF NOT EXISTS pg_partman SCHEMA partman;
-- Partitions up to 2027-12 exist from changeset 001; pg_partman continues from 2028-01 so ranges never overlap.
-- Retention for the pre-created 2026/2027 partitions is handled by the runbook "drop-activity-partitions".
SELECT partman.create_parent(p_parent_table => 'public.activity_event', p_control => 'local_date',
                             p_interval => '1 month', p_premake => 3, p_start_partition => '2028-01-01');
UPDATE partman.part_config SET retention = '13 months', retention_keep_table = false
 WHERE parent_table = 'public.activity_event';
--rollback DELETE FROM partman.part_config WHERE parent_table = 'public.activity_event';

--changeset tracking:003-projections
CREATE TABLE habit_ref (
  id             uuid PRIMARY KEY,
  org_id         uuid           NOT NULL,
  owner_id       uuid           NOT NULL,
  activity_type  varchar(40)    NOT NULL,
  unit           varchar(20)    NOT NULL,
  target_value   numeric(12, 2) NOT NULL,
  period         varchar(10)    NOT NULL,
  timezone       varchar(64)    NOT NULL,
  status         varchar(10)    NOT NULL,
  source_version bigint         NOT NULL,
  version        bigint         NOT NULL DEFAULT 0,
  created_at     timestamptz    NOT NULL DEFAULT now(),
  updated_at     timestamptz    NOT NULL DEFAULT now()
);
CREATE INDEX ix_habit_ref_owner ON habit_ref (owner_id) WHERE status = 'ACTIVE';

CREATE TABLE team_goal_ref (
  id             uuid PRIMARY KEY,
  org_id         uuid           NOT NULL,
  node_path      text           NOT NULL,
  activity_type  varchar(40)    NOT NULL,
  target_value   numeric(12, 2) NOT NULL,
  period         varchar(10)    NOT NULL,
  start_date     date           NOT NULL,
  end_date       date,
  status         varchar(10)    NOT NULL,
  source_version bigint         NOT NULL,
  version        bigint         NOT NULL DEFAULT 0,
  created_at     timestamptz    NOT NULL DEFAULT now(),
  updated_at     timestamptz    NOT NULL DEFAULT now()
);

CREATE TABLE activity_type_ref (
  id            uuid PRIMARY KEY,
  org_id        uuid           NOT NULL,
  code          varchar(40)    NOT NULL,
  unit          varchar(20)    NOT NULL,
  sensitive     boolean        NOT NULL,
  max_per_event numeric(12, 2) NOT NULL,
  max_per_day   numeric(12, 2) NOT NULL,
  active        boolean        NOT NULL,
  version       bigint         NOT NULL DEFAULT 0,
  created_at    timestamptz    NOT NULL DEFAULT now(),
  updated_at    timestamptz    NOT NULL DEFAULT now(),
  CONSTRAINT uq_activity_type_ref_code UNIQUE (org_id, code)
);
--rollback DROP TABLE activity_type_ref; DROP TABLE team_goal_ref; DROP TABLE habit_ref;
