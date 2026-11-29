--liquibase formatted sql

--changeset challenge:002-unique-alias
-- One alias per challenge on the individual board (case-insensitive), among people who opted in.
CREATE UNIQUE INDEX uq_enrollment_alias ON enrollment (challenge_id, lower(alias))
  WHERE status = 'ACTIVE' AND leaderboard_opt_in;
--rollback DROP INDEX uq_enrollment_alias;
