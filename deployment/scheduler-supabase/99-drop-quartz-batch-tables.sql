-- 01-create-quartz-batch-tables.sql 로 만든 테이블을 지운다(되돌리기용).
-- 스케줄러를 MySQL 로 되돌린 뒤, Supabase 에 남은 스케줄러 이력이 필요 없을 때만 실행한다.
-- 스케줄러 컨테이너가 Supabase 에 붙어 있는 동안에는 실행하지 않는다.
--   psql -v ON_ERROR_STOP=1 -f 99-drop-quartz-batch-tables.sql

BEGIN;

DROP TABLE IF EXISTS qrtz_fired_triggers;
DROP TABLE IF EXISTS qrtz_paused_trigger_grps;
DROP TABLE IF EXISTS qrtz_scheduler_state;
DROP TABLE IF EXISTS qrtz_locks;
DROP TABLE IF EXISTS qrtz_simple_triggers;
DROP TABLE IF EXISTS qrtz_cron_triggers;
DROP TABLE IF EXISTS qrtz_simprop_triggers;
DROP TABLE IF EXISTS qrtz_blob_triggers;
DROP TABLE IF EXISTS qrtz_triggers;
DROP TABLE IF EXISTS qrtz_job_details;
DROP TABLE IF EXISTS qrtz_calendars;

DROP TABLE IF EXISTS batch_step_execution_context;
DROP TABLE IF EXISTS batch_job_execution_context;
DROP TABLE IF EXISTS batch_step_execution;
DROP TABLE IF EXISTS batch_job_execution_params;
DROP TABLE IF EXISTS batch_job_execution;
DROP TABLE IF EXISTS batch_job_instance;
DROP SEQUENCE IF EXISTS batch_step_execution_seq;
DROP SEQUENCE IF EXISTS batch_job_execution_seq;
DROP SEQUENCE IF EXISTS batch_job_seq;

COMMIT;
