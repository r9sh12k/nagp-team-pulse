--liquibase formatted sql

--changeset identity:008-drop-idp-subject
-- Sign-in is email + password only: corporate SSO federation was removed, so the IdP subject link goes too.
ALTER TABLE employee DROP CONSTRAINT IF EXISTS uq_employee_idp_subject;
ALTER TABLE employee DROP COLUMN IF EXISTS idp_subject;
--rollback ALTER TABLE employee ADD COLUMN idp_subject varchar(200);
--rollback ALTER TABLE employee ADD CONSTRAINT uq_employee_idp_subject UNIQUE (idp_subject);
