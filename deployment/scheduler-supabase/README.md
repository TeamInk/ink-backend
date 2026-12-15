# 스케줄러(ink-scheduler) Supabase 전환 적용 절차

브랜치 `feature/scheduler-supabase` 를 운영(홈 서버 `ink_backend_scheduler`)에 적용하는 순서다.
이 문서 작성 시점(2026-12-15)에는 **아무것도 적용하지 않았다.** 아래 단계 중 Supabase 쓰기, push/PR, 배포는 사용자 승인 뒤에 한다.

## 1. 무엇이 바뀌나

| 항목 | 전 | 후 |
| --- | --- | --- |
| DB | 홈 서버 MySQL(`ink_mysql`) | Supabase Postgres (api/admin 과 같은 `supabase.env`) |
| 잡 생성 | 3개 모두 `NoSuchMethodException` 으로 실행 안 됨 | 생성자 주입으로 생성, 실행됨 |
| 스케줄러 | 잡마다 하나씩 3개(스레드 10개씩, 1초마다 체크인) | `InkScheduler` 하나(스레드 3개, 15초마다 체크인, instanceId AUTO) |
| Quartz delegate | StdJDBCDelegate | DB 가 Postgres 면 자동으로 `PostgreSQLDelegate` (MySQL/H2 는 그대로) |
| `QRTZ_*` 테이블 | 기동할 때마다 지우고 다시 만듦(`initialize-schema: always`) | 내장 DB(H2, 테스트)에서만 자동 생성. 운영은 아래 SQL 로 한 번 만듦 |
| `BATCH_*` 테이블 | MySQL 에 있음 | Supabase 에 없음 → 아래 SQL 로 만듦 |
| 오늘의 질문 배치 | 빈 파라미터라 첫 완료 뒤 영원히 "이미 완료"로 실행 안 됨 | 실행 날짜(`runDate`, 서울 기준)를 파라미터로 써서 하루 한 번 실행 |
| 오늘의 표현 유지 | 3건 이상일 때 지우는 조건 오류(3건이면 안 지움) | 2건 초과분을 지움 |
| DB 연결 수 | - | 최대 2 (`SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=2`) |

**적용하면 매일 00:00(KST)에 모든 회원의 "오늘의 질문"이 다시 골라지고, "오늘의 표현" 2건이 바뀐다.**
Spring Batch 기록상 2022-07 이후 멈춰 있던 동작이 다시 시작되는 것이다. 앱 사용자에게 보이는 변화다.
(오늘의 질문은 글 작성 뒤 API 가 따로 다시 고르기도 한다. 이번 변경과 별개로 그대로 동작한다.)

## 2. 사전 조건

1. PR #66 이 `main` 에 병합되어 api/admin 이 저장소 설정(`supabase.env`)으로 정상 배포된 상태.
   - 참고: PR #66 병합 때 `ink-core/**` 변경 때문에 스케줄러 워크플로도 돈다. 그때 배포되는 것은 **예전 스케줄러(MySQL, 잡 실패 상태 그대로)** 다. 영향 없음.
   - 2026-12-15 확인: PR #66 은 merge commit `6b626b5` 로 병합됐고, api/admin/scheduler 가 모두 `6b626b5` 이미지로 다시 떴다(api/admin 은 Supabase, scheduler 는 MySQL 그대로).
2. 이 브랜치에 갱신된 `main` 을 병합하고 새 PR 을 연다(2026-12-15 병합 완료, 충돌 없음, 6절 참고).
3. 서버 `/data/docker-images/ink/supabase.env` 가 있어야 한다(api/admin 이 이미 쓰는 파일. 스케줄러 compose 도 같은 폴더에 있다).

## 3. 순서

### 3-1. Supabase 에 테이블 만들기 (PR 병합 전에)

스케줄러 PR 을 병합하면 바로 배포되므로, **테이블을 먼저 만든다.** 테이블이 없으면 스케줄러 기동이 실패하고 `restart: always` 로 재시작을 반복한다(api/admin 에는 영향 없음, 연결은 최대 2개).

```bash
cd deployment/scheduler-supabase
# psql 접속 정보: HANDOFF.md 의 ~/.config/ink-supabase/psql.env (Session pooler)
docker run --rm -i --env-file ~/.config/ink-supabase/psql.env postgres:16-alpine \
  psql -v ON_ERROR_STOP=1 < 01-create-quartz-batch-tables.sql
```

- 만드는 것: `qrtz_*` 11개 테이블 + 인덱스, `batch_*` 6개 테이블 + 시퀀스 3개.
- 출처: quartz-2.3.2 `tables_postgres.sql`, spring-batch-core-4.3.3 `schema-postgresql.sql`. DROP 문을 빼고 `IF NOT EXISTS` 를 붙여 여러 번 실행해도 안전하다. 한 트랜잭션이라 실패하면 아무것도 남지 않는다.
- RLS: 만든 테이블 모두 `ENABLE ROW LEVEL SECURITY`(정책 없음 = REST API 의 anon/authenticated 접근 차단). 앱 테이블과 같은 방식이다. 스케줄러는 테이블 소유자(postgres)로 접속하므로 영향이 없다. 시퀀스 3개는 RLS 가 없어 anon/authenticated 권한을 회수한다.
- 기존 MySQL 의 `QRTZ_*`/`BATCH_*` 이력(약 118MB)은 옮기지 않는다. 필요 없다(트리거는 기동 때 다시 등록되고, 배치 이력은 날짜 파라미터라 새로 쌓인다).

확인 쿼리:

```sql
-- 20 이어야 한다 (qrtz 11 + batch 6 + 시퀀스 3)
select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace
 where n.nspname = 'public' and (c.relname like 'qrtz\_%' or c.relname like 'batch\_%') and c.relkind in ('r','S');
-- 0 이어야 한다 (RLS 꺼진 테이블)
select count(*) from pg_tables where schemaname = 'public'
 and (tablename like 'qrtz\_%' or tablename like 'batch\_%') and not rowsecurity;
```

### 3-2. 데이터 점검 (읽기만)

```sql
-- 오늘의 표현 id 시퀀스가 최대 id 보다 앞서 있는지 (뒤처지면 유지 잡이 insert 할 때 중복 키 오류)
select (select max(id) from today_useful_expression) max_id, last_value from today_useful_expression_id_seq;
-- 오늘의 질문 행이 없는 회원 수 (배치는 이 회원들을 건너뛴다. 로그에 WARN 으로 남는다)
select count(*) from member m where not exists (select 1 from today_question t where t.member_id = m.member_id);
-- useful_expression 이 비어 있으면 표현 잡이 실패한다
select count(*) from useful_expression;
```

시퀀스 이름은 로컬(Liquibase 로 만든 Postgres)에서 `today_useful_expression_id_seq` 였다. 다르면 `select pg_get_serial_sequence('today_useful_expression','id')` 로 확인한다. 이관 때 `fix-sequences.sql` 로 맞췄다면 문제없다.

### 3-3. 배포

1. 서버 compose 백업: `cp /data/docker-images/ink/docker-compose-scheduler-dev.yml /data/docker-images/ink/docker-compose-scheduler-dev.yml.bak-mysql`
2. 스케줄러 PR 병합 → `Test and Deploy with Noti - Scheduler - Dev` 워크플로가 이미지 빌드, 서버 compose 덮어쓰기, `up -d --force-recreate` 를 한다.
   - CI SSH 가 실패하면(TODO.md #2) 이미지 푸시까지만 된다. 그때는 서버에서 compose 의 이미지 태그를 새 커밋 7자리로 바꾸고 `env_file: ./supabase.env`, 풀 크기, 로그 수준을 저장소 compose 와 같게 맞춘 뒤:
     `cd /data/docker-images/ink && docker compose -f docker-compose-scheduler-dev.yml --project-name ink-backend-scheduler up -d --force-recreate`

### 3-4. 배포 뒤 확인

```bash
docker logs --since 10m ink_backend_scheduler 2>&1 | grep -E "driverDelegateClass|InkScheduler_.*started|NoSuchMethod|ERROR"
```

- `Quartz driverDelegateClass : org.quartz.impl.jdbcjobstore.PostgreSQLDelegate`
- `Scheduler InkScheduler_$_<인스턴스ID> started.`
- `NoSuchMethodException` 이 없어야 한다.

```sql
select trigger_name, trigger_state, to_timestamp(next_fire_time/1000) at time zone 'Asia/Seoul' as next_kst from qrtz_triggers;
-- 3행, 모두 WAITING (ERROR 가 없어야 함)
```

다음 날 00:00 이 지난 뒤:

```sql
select i.job_instance_id, p.string_val as run_date, e.status, e.start_time
  from batch_job_instance i join batch_job_execution e using (job_instance_id)
  join batch_job_execution_params p using (job_execution_id) order by 1 desc limit 5;
-- run_date = 그날 날짜, status = COMPLETED
select max(mod_date) from today_question;           -- 00:00 직후
select id, exp_id, mod_date from today_useful_expression;
```

로그: `job : todayQuestionRefreshJob executed, runDate : yyyy-MM-dd, status : COMPLETED`, `오늘의 표현 다시 고름 : [..]`.

### 3-5. 연결 수 확인

무료 플랜 Session pooler 한도 15 안에서 api 8 + admin 3 + scheduler 2 = 13.
(AWS 이전 브랜치는 api 4, admin 2 로 줄인다. 그쪽이 적용되면 4 + 2 + 2 = 8.)

```sql
select usename, application_name, client_addr, state, count(*)
  from pg_stat_activity where datname = 'postgres' group by 1,2,3,4 order by 5 desc;
```

pgjdbc 의 `application_name` 기본값은 `PostgreSQL JDBC Driver` 라 세 앱이 구분되지 않는다. 합계가 13 이하인지만 본다(풀러를 거치면 `client_addr` 도 풀러 주소다).
스케줄러를 켜기 전과 후의 합계 차이가 2 이하인지 보면 된다. 로컬 검증에서는 스케줄러 연결이 늘 2개였다.

## 4. 되돌리기

가장 빠른 방법(DB 쓰기 중단만 필요할 때): `docker stop ink_backend_scheduler`. api/admin 에 영향 없다. 다시 켜려면 `docker start`.

MySQL 로 되돌리기:

1. 백업한 compose 로 복구: `cp docker-compose-scheduler-dev.yml.bak-mysql docker-compose-scheduler-dev.yml`
2. `docker compose -f docker-compose-scheduler-dev.yml --project-name ink-backend-scheduler up -d --force-recreate`
   → 예전 이미지(백업 시점의 태그. PR #66 배포 뒤라면 `6b626b5`), MySQL(`ink_mysql`) 연결, 잡은 예전처럼 실행되지 않는 상태로 돌아간다.
3. 저장소도 되돌릴 때는 스케줄러 PR 의 병합 커밋을 `git revert` 한다(병합하면 워크플로가 다시 배포하므로 1~2 대신 이것만 해도 된다).
   - 주의: revert 하지 않고 새 코드를 MySQL 에 붙이면(=compose 의 `env_file` 만 뺀 경우) 새 코드는 MySQL 의 `QRTZ_*` 를 더 이상 지우지 않고 `InkScheduler` 이름으로 새 행을 쓴다. 이 조합은 로컬에서 실행해 보지 않았다.
4. Supabase 의 `qrtz_*`/`batch_*` 는 남겨 둬도 무해하다. 지우려면 스케줄러가 Supabase 에 붙어 있지 않을 때 `99-drop-quartz-batch-tables.sql` 을 실행한다.

참고: API 는 이미 Supabase 를 쓰므로 MySQL 의 앱 데이터는 12/14 이후 갱신되지 않는다. MySQL 로 되돌린 스케줄러는 쓸모 있는 일을 하지 않는다. 실질적인 "끄기"는 컨테이너 정지다.

## 5. 로컬 검증 기록 (2026-12-15, devpc)

- 임시 컨테이너 `ink_schedtest_pg`(postgres:16-alpine, 127.0.0.1:15433, 네트워크 `ink_schedtest_net`)에 `anon`/`authenticated` 역할과 Supabase 식 기본 권한을 흉내 내고 `01-*.sql` 을 두 번 실행: 오류 없음, RLS 켜짐, anon 으로 `qrtz_locks` 0행, `batch_job_seq` 권한 거부.
- 스케줄러 jar 를 Postgres 에 붙여 실행(앱 스키마는 Liquibase, 시드는 `local-test-data.sql`). libfaketime 으로 시계를 옮겨:
  - 12/15 23:59:30 기동 → 00:00 에 `runDate=2026-12-16` COMPLETED, 회원 3명 today_question 변경, 오늘의 표현 다시 고름.
  - 재기동(12/16 23:59:40) → 00:00 에 `runDate=2026-12-17` COMPLETED(둘째 날 실행 확인). 트리거 3개 WAITING, 테이블 RLS 유지(재생성 안 됨).
  - 실행 중 DB 연결 수 계속 2.
- 시드 SQL 이 id 를 직접 넣어 `today_useful_expression` 시퀀스가 뒤처져 유지 잡 첫 insert 가 중복 키로 한 번 실패했다(시험 데이터 문제, 3-2 의 시퀀스 점검 항목으로 반영).
- 검증 뒤 임시 컨테이너·네트워크·이미지를 지웠다.

## 6. 병합 충돌 점검 (2026-12-15, 버려도 되는 임시 clone 에서 시뮬레이션)

이 브랜치는 PR #66 브랜치(`feature/supabase-postgres`, `96eaf13`) 끝에서 갈랐다. `main`(`a388005`)은 `96eaf13` 의 조상이다.

| 시나리오 | 결과 |
| --- | --- |
| PR #66 을 merge commit 으로 병합한 `main` 을 이 브랜치에 병합 | 충돌 없음, 파일 내용 변화 없음 |
| PR #66 을 squash 로 병합한 `main` 을 이 브랜치에 병합 | 충돌 없음, 파일 내용 변화 없음 |
| `feature/aws-api-migration-prep` 과 이 브랜치를 병합 | 충돌 없음 (스케줄러 쪽 파일이 겹치지 않음) |

PR #66 에 이 시점 뒤로 커밋이 더 붙으면 다시 확인해야 한다.

실제 결과(2026-12-15): PR #66 은 merge commit(`6b626b5`, 부모 `a388005`·`96eaf13`)으로 병합됐다. `origin/main` 을 이 브랜치에 `git merge` 했고 충돌 없이 병합 전과 파일 내용이 같았다. 병합 뒤 ink-core 103개, ink-scheduler 10개 테스트 통과.

## 7. 참고: `instanceId = AUTO` 와 호스트 이름

Quartz `instanceId = AUTO` 는 `InetAddress.getLocalHost()` 로 호스트 이름을 풀어 ID 를 만든다. 호스트 이름이 풀리지 않으면
`Cannot run without an instance id` 로 기동이 실패한다. 보통의 Docker 컨테이너는 `/etc/hosts` 에 자기 이름이 있어 문제없다
(로컬 기동·테스트에서 확인). `--network none` 으로 테스트를 돌리면 이 오류로 스케줄러 테스트 9개가 실패하므로 네트워크를 켜고 돌린다.
