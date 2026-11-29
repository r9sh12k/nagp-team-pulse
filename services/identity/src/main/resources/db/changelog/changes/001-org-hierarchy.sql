--liquibase formatted sql
-- Organization hierarchy (Backend.md §4.2, ADR-002): org_node supertype with typed extension tables,
-- materialized path, and level rules enforced IN THE DATABASE (invariant I1).

--changeset identity:001-org-node
CREATE TABLE org_node (
  id          uuid PRIMARY KEY,
  org_id      uuid        NOT NULL,
  node_type   varchar(10) NOT NULL CHECK (node_type IN ('ORG','BU','ACCOUNT','PROJECT')),
  parent_id   uuid,
  parent_type varchar(10),
  code        varchar(40)  NOT NULL,
  name        varchar(200) NOT NULL,
  path        text         NOT NULL,
  status      varchar(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ARCHIVED')),
  version     bigint       NOT NULL DEFAULT 0,
  created_at  timestamptz  NOT NULL DEFAULT now(),
  updated_at  timestamptz  NOT NULL DEFAULT now(),
  CONSTRAINT uq_org_node_id_type UNIQUE (id, node_type),
  CONSTRAINT fk_org_node_parent  FOREIGN KEY (parent_id, parent_type) REFERENCES org_node (id, node_type),
  CONSTRAINT ck_org_node_level CHECK (
       (node_type = 'ORG'     AND parent_id IS NULL AND parent_type IS NULL)
    OR (node_type = 'BU'      AND parent_type = 'ORG')
    OR (node_type = 'ACCOUNT' AND parent_type = 'BU')
    OR (node_type = 'PROJECT' AND parent_type = 'ACCOUNT')),
  CONSTRAINT uq_org_node_sibling_code UNIQUE NULLS NOT DISTINCT (parent_id, code)
);
CREATE INDEX ix_org_node_path ON org_node (path text_pattern_ops);
CREATE INDEX ix_org_node_org ON org_node (org_id);
--rollback DROP TABLE org_node;

--changeset identity:001-typed-nodes
-- Class-table inheritance: level-specific attributes share the org_node primary key.
CREATE TABLE business_unit (
  id          uuid PRIMARY KEY REFERENCES org_node (id) ON DELETE CASCADE,
  cost_centre varchar(40)
);
CREATE TABLE account (
  id          uuid PRIMARY KEY REFERENCES org_node (id) ON DELETE CASCADE,
  client_name varchar(200)
);
CREATE TABLE project (
  id         uuid PRIMARY KEY REFERENCES org_node (id) ON DELETE CASCADE,
  start_date date,
  end_date   date,
  CONSTRAINT ck_project_dates CHECK (end_date IS NULL OR start_date IS NULL OR end_date >= start_date)
);
--rollback DROP TABLE project; DROP TABLE account; DROP TABLE business_unit;
