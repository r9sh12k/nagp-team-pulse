--liquibase formatted sql
-- Role catalog with allowed scope types (P1.3). Mirrors com.teampulse.security.Role; a unit test
-- keeps the two in sync.

--changeset identity:006-seed-roles
INSERT INTO role (code, allowed_scope_types) VALUES
  ('TEAM_LEAD',      'PROJECT'),
  ('MANAGER',        'PROJECT,ACCOUNT,BU'),
  ('WELLNESS_ADMIN', 'BU,ORG'),
  ('ORG_ADMIN',      'ORG'),
  ('SUPPORT_OPS',    'ORG');
--rollback DELETE FROM role WHERE code IN ('TEAM_LEAD','MANAGER','WELLNESS_ADMIN','ORG_ADMIN','SUPPORT_OPS');
