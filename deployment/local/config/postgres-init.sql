-- Local equivalent of teampulse-infra/modules/rds/bootstrap.sql.tftpl (ADR-011): one database per
-- service with a *_migrator (DDL) and an *_app (DML) user. Passwords equal the user names — LOCAL ONLY.

CREATE ROLE identity_migrator LOGIN PASSWORD 'identity_migrator';
CREATE ROLE identity_app LOGIN PASSWORD 'identity_app';
CREATE DATABASE identity_db OWNER identity_migrator;

CREATE ROLE habit_migrator LOGIN PASSWORD 'habit_migrator';
CREATE ROLE habit_app LOGIN PASSWORD 'habit_app';
CREATE DATABASE habit_db OWNER habit_migrator;

CREATE ROLE tracking_migrator LOGIN PASSWORD 'tracking_migrator';
CREATE ROLE tracking_app LOGIN PASSWORD 'tracking_app';
CREATE DATABASE tracking_db OWNER tracking_migrator;

CREATE ROLE challenge_migrator LOGIN PASSWORD 'challenge_migrator';
CREATE ROLE challenge_app LOGIN PASSWORD 'challenge_app';
CREATE DATABASE challenge_db OWNER challenge_migrator;

CREATE ROLE notification_migrator LOGIN PASSWORD 'notification_migrator';
CREATE ROLE notification_app LOGIN PASSWORD 'notification_app';
CREATE DATABASE notification_db OWNER notification_migrator;

CREATE ROLE bff_migrator LOGIN PASSWORD 'bff_migrator';
CREATE ROLE bff_app LOGIN PASSWORD 'bff_app';
CREATE DATABASE bff_db OWNER bff_migrator;

-- The *_app users get DML on everything their migrator creates.
\connect identity_db
ALTER DEFAULT PRIVILEGES FOR ROLE identity_migrator IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO identity_app;
GRANT USAGE ON SCHEMA public TO identity_app;
\connect habit_db
ALTER DEFAULT PRIVILEGES FOR ROLE habit_migrator IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO habit_app;
GRANT USAGE ON SCHEMA public TO habit_app;
\connect tracking_db
ALTER DEFAULT PRIVILEGES FOR ROLE tracking_migrator IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO tracking_app;
GRANT USAGE ON SCHEMA public TO tracking_app;
\connect challenge_db
ALTER DEFAULT PRIVILEGES FOR ROLE challenge_migrator IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO challenge_app;
GRANT USAGE ON SCHEMA public TO challenge_app;
\connect notification_db
ALTER DEFAULT PRIVILEGES FOR ROLE notification_migrator IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO notification_app;
GRANT USAGE ON SCHEMA public TO notification_app;
\connect bff_db
ALTER DEFAULT PRIVILEGES FOR ROLE bff_migrator IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO bff_app;
GRANT USAGE ON SCHEMA public TO bff_app;
