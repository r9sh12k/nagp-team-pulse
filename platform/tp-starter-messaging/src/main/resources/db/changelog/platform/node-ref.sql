--liquibase formatted sql
-- Local projection of the organization hierarchy (fed by OrgNode* events). Include from a service changelog:
--   - include: { file: classpath:db/changelog/platform/node-ref.sql }

--changeset platform:node-ref-001
CREATE TABLE node_ref (
  id         uuid PRIMARY KEY,
  org_id     uuid         NOT NULL,
  node_type  varchar(10)  NOT NULL,
  name       varchar(200) NOT NULL,
  path       text         NOT NULL,
  status     varchar(10)  NOT NULL DEFAULT 'ACTIVE',
  updated_at timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX ix_node_ref_path ON node_ref (path text_pattern_ops);
--rollback DROP TABLE node_ref;
