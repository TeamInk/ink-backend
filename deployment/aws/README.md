# ink API 컨테이너 AWS 이전 준비

작성: 2026-12-14. `HANDOFF.md` Next Steps 3번(API 컨테이너 이전)의 준비물이다.
대상은 **API(`ink_backend_api`)만**이다. 어드민·스케줄러는 홈서버에 그대로 둔다(이전 여부는 따로 정한다).

## 0. 전제와 확인한 사실

| 항목 | 내용 | 근거 |
|---|---|---|
| 서버 상태 | API 는 무상태. 업로드 이미지는 S3(`mureng`, CloudFront `ink-media.hkpark.net`)에 저장 | `S3FileUploader`, `application-dev.yml`. 운영 컨테이너 마운트는 ext-lib 와 gradle 캐시 볼륨뿐 |
| 서버에 필요한 파일 | `supabase.env`, `letsencrypt/acme.json`, Traefik 설정, CI 가 복사하는 compose | `deployment/docker-compose-api-dev.yml`, 워크플로 |
| 이미지 | `docker.io/hygoogi/ink-api:<sha7>`, **amd64 전용**, 약 780MB | `docker image inspect` |
| 메모리 | API 컨테이너 RSS 약 740MB, 힙 사용 약 240MB(힙 최대값 미지정 → 호스트 RAM 의 1/4) | `docker stats`, `jcmd GC.heap_info` (2026-12-14) |
| DB | Supabase Session pooler `aws-0-ap-northeast-2.pooler.supabase.com:5432`, 현재 앱 연결 11개(API 8 + 어드민 3) | `pg_stat_activity` |
| CI | `docker-compose`(v1 이름)를 SSH 로 호출, `secrets.SSH_HOST/SSH_PORT/SSH_USERNAME/SSH_PRIVATE_KEY`, `vars.PATH_TO_REMOTE` 사용 | `.github/workflows/test-and-deploy-api-dev.yaml` |

2GB 인스턴스에서 API 하나만 돌리면 기본 힙 최대값이 512MB 가 되어 지금 사용량(240MB)으로 충분하다. 어드민까지 같은 서버에 올릴 때는 두 compose 에 `JAVA_TOOL_OPTIONS=-Xmx512m` 처럼 힙을 고정하는 것이 좋다.

## 1. 정해야 할 것 (사용자 결정)

1. **호스팅 방식**: 권장은 Lightsail 서울 2GB(Ubuntu 22.04/24.04, x86). HANDOFF 기준 월 $12, 가격은 이 문서 작성 때 다시 확인하지 않았다.
   - 대안: EC2 t3.small(+EBS, 퍼블릭 IPv4 요금 별도). 같은 스크립트로 된다.
   - Graviton(ARM) 계열은 쓰면 안 된다. 이미지가 amd64 전용이다.
2. **AWS 계정과 작업 주체**: 콘솔에서 사람이 직접 만들지, `aws` CLI 자격 증명을 줘서 맡길지. devpc 에는 `aws` CLI 가 없다.
3. **인증서 처리**: 새로 발급(권장, DNS 전환 직후 1~2분 인증서 오류 가능) 또는 홈서버 `acme.json` 복사(개인키 포함, 안전한 경로로만 옮길 것).
4. **PR #66 병합 순서**: 병합 → 홈서버에서 배포 검증 → 이전 순서를 권장한다. 이전 전에 병합하지 않으면 새 서버는 ext-lib 우회(드라이버 jar 마운트)를 그대로 옮겨야 한다.

## 2. 인스턴스 생성 (사람, AWS 콘솔)

1. Lightsail → 인스턴스 생성: 리전 서울(ap-northeast-2), Linux/Unix, OS Only → Ubuntu, 2GB 플랜.
2. "Launch script" 에 `bootstrap.sh` 내용을 붙여 넣는다(배포 사용자 기본값 `ubuntu`). 붙이지 않았으면 생성 후 SSH 로 `sudo bash bootstrap.sh`.
3. **고정 IP(Static IP)** 를 만들어 인스턴스에 붙인다. 붙이지 않으면 재시작 때 IP 가 바뀐다.
4. 방화벽(Networking): 22, 80, 443 만 연다. 8000·8082 는 열지 않는다.
   - 22 는 가능하면 관리자 IP 로 제한. 단 GitHub Actions 러너 IP 는 고정되지 않으므로 CI 배포를 유지하려면 22 를 전체에 열어 둬야 한다(키 인증만 허용).

## 3. 서버 준비 (사람 또는 에이전트, SSH)

```bash
# 저장소의 deployment/aws/ 를 서버로 복사 (devpc 에서)
scp -r deployment/aws ubuntu@<고정IP>:~/ink-aws

# 서버에서
sudo bash ~/ink-aws/bootstrap.sh          # launch script 로 이미 돌았으면 생략(다시 돌려도 안전)
exit; ssh ubuntu@<고정IP>                  # docker 그룹 반영을 위해 재접속

cd /data/docker-images/ink
cp ~/ink-aws/docker-compose-traefik.yml ~/ink-aws/traefik-config.yaml .
install -m 600 /dev/null supabase.env && vi supabase.env   # 값은 홈서버 /data/docker-images/ink/supabase.env 와 동일
```

CI 배포 공개키를 `~/.ssh/authorized_keys` 에 추가한다. 홈서버 `~/.ssh/authorized_keys` 에 이미 있는 CI 키 줄을 그대로 옮기면 된다(공개키라 비밀값이 아니다).

점검:

```bash
bash ~/ink-aws/preflight.sh       # 모든 항목 [OK] 가 나와야 한다
```

## 4. 첫 기동 (DNS 전환 전)

```bash
cd /data/docker-images/ink
docker compose -f docker-compose-traefik.yml --project-name traefik up -d
```

API 는 두 방법 중 하나로 띄운다.

- **(권장) CI 로 배포**: 아래 5절의 GitHub 설정을 바꾼 뒤 워크플로 "Test and Deploy with Noti - Api - Dev" 를 `workflow_dispatch` 로 실행. 단, PR #66 병합 후여야 한다(병합 전 `main` 은 MySQL compose 라 Supabase 로 붙지 않는다).
- **수동**: 홈서버 `/data/docker-images/ink/docker-compose-api-dev.yml` 을 복사해 그대로 띄운다. PR #66 병합 전이면 `ext-lib/postgresql-42.2.20.jar` 도 함께 복사해야 한다.

**DB 연결 수 주의**: 홈서버 API(8) + 어드민(3) + 새 API(8) = 19 로, Supabase Free Session pooler 한도(15 안팎으로 알려짐, 미확인)를 넘을 수 있다. 겹치는 동안에는 새 API 를 작은 풀로 띄운다:

```bash
# 수동 기동 시 compose 의 SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=8 을 3 으로 바꿔 띄우고,
# DNS 전환 후 홈서버 API 를 내린 다음 8 로 되돌린다(또는 CI 재배포).
```

DNS 전환 전 점검(이 서버의 Traefik 라우팅을 `--resolve` 로 확인):

```bash
bash ~/ink-aws/preflight.sh --smoke
```

`https://dev.hkpark.net` 인증서 경고는 DNS 전환 전이라 정상이다.

## 5. 전환 (사람)

순서:

1. Route 53 에서 TTL 을 미리 60초로 낮춘다(전환 하루 전 권장).
2. `dev.hkpark.net` A 레코드를 고정 IP 로 변경. (`admindev.hkpark.net` 은 바꾸지 않는다.)
3. 새 서버에서 Traefik 이 인증서를 받는지 확인: `docker logs traefik-traefik-1 2>&1 | grep -i acme`, 다시 `preflight.sh --smoke`.
4. 외부에서 `curl https://dev.hkpark.net/api/test` 200 확인.
5. 홈서버 API 를 내린다: `docker compose -p ink-backend-api -f docker-compose-api-dev.yml down` (홈서버 Traefik 은 어드민 때문에 유지).
6. 새 API 풀 크기를 8 로 되돌린다(수동 기동했을 때).
7. GitHub 저장소 설정 변경:
   - `SSH_HOST` → 고정 IP, `SSH_USERNAME` → `ubuntu`, `SSH_PORT` → 22
   - `vars.PATH_TO_REMOTE` → `/data/docker-images/ink`(bootstrap 기본값과 맞춤)
   - 주의: 이 시크릿은 어드민·스케줄러·Traefik 워크플로도 같이 쓴다. 공용 `SSH_*` 를 바꾸면 그 배포도 전부 새 서버로 간다. → **사용자 결정 필요**
   - **API 만 옮길 때(어드민·스케줄러는 홈서버 유지)**: 공용 `SSH_*` 와 `PATH_TO_REMOTE` 는 그대로 두고 API 전용 값을 추가한다.
     API 워크플로(`test-and-deploy-api-dev.yaml`)는 아래 값이 있으면 그것을, 없으면 공용 값을 쓴다(2026-12-14 반영. 추가하지 않으면 지금과 동작이 같다).

     | API 전용(추가) | 없을 때 쓰는 공용 값 | 새 서버 값 |
     |---|---|---|
     | secret `SSH_HOST_API` | `SSH_HOST` | 고정 IP |
     | secret `SSH_PORT_API` | `SSH_PORT` | `22` |
     | secret `SSH_USERNAME_API` | `SSH_USERNAME` | `ubuntu` |
     | secret `SSH_PRIVATE_KEY_API` | `SSH_PRIVATE_KEY` | 생략 가능(같은 CI 키의 공개키를 새 서버 `authorized_keys` 에 넣었으면) |
     | variable `PATH_TO_REMOTE_API` | `PATH_TO_REMOTE` | `/data/docker-images/ink` |

     원복할 때는 `*_API` 값만 지우면 된다.
8. 앱에서 로그인·글 작성·이미지 업로드를 한 번 해 본다.

## 6. 원복

1. Route 53 A 레코드를 홈서버 공인 IP(58.236.41.91)로 되돌린다.
2. 홈서버에서 API 재기동: `cd /data/docker-images/ink && docker compose -p ink-backend-api -f docker-compose-api-dev.yml up -d`
3. GitHub `SSH_*` 시크릿을 되돌린다(API 전용 `*_API` 값을 썼다면 그 값만 지운다).
DB 는 양쪽 모두 Supabase 라 데이터 손실은 없다.

## 7. 남은 위험

- `logback-spring.xml` 의 `AwsLogsAppender`(CloudWatch, ERROR 만 전송)는 AWS 자격 증명이 없으면 전송하지 않는다. 지금 홈서버도 같은 상태로 보인다. EC2 에 IAM 역할을 붙이면 실제로 전송되기 시작한다(로그 그룹 `ink-log`).
- Supabase Free 는 일주일가량 요청이 없으면 일시 정지된다. API 이전과 무관하지만, 테스트 앱이라 실제로 일어날 수 있다.
- Lightsail 2GB 에 이미지(약 780MB)를 받으면 디스크 여유를 본다. `docker image prune` 을 주기적으로 해야 한다(CI 배포마다 새 태그가 쌓임).

## 8. 로컬 리허설 결과 (2026-12-14, devpc)

AWS 에 아무것도 만들지 않고, devpc 에서 "새 서버"를 흉내 낸 컨테이너로 2~4절 절차를 돌려 봤다.

| 단계 | 방법 | 결과 |
|---|---|---|
| 이미지 빌드 | 브랜치 HEAD 를 `gradle:6.8.3-jdk11` 컨테이너에서 `:ink-core:test :ink-api:test :ink-api:bootJar` 실행 후 `ink-api/Dockerfile` 로 빌드 | 테스트 ink-core 103 / ink-api 132(3 skip) 모두 통과. jar 에 `postgresql-42.2.20.jar` 포함 → 새 서버에 ext-lib 우회가 필요 없다. 이미지 amd64, 약 780MB |
| 서버 초기 구성 | 특권 `ubuntu:24.04` 컨테이너(내부 dockerd)에서 `bootstrap.sh` 두 번 실행 | 두 번 모두 성공(멱등). Docker 29 / Compose v5, `docker-compose` 호환 명령, `ink_default`, `acme.json`(600), 로그 로테이션 확인 |
| 배포 전 점검 | `preflight.sh` | supabase.env 작성 전 `[FAIL]` 1건(의도대로), 작성 후 전부 `[OK]` |
| Traefik 기동 | `docker-compose-traefik.yml` 그대로 | 80→443 리다이렉트(301), 대시보드 127.0.0.1 한정 |
| API 기동 | CI 와 같게 `envsubst` 로 `deployment/docker-compose-api-dev.yml` 치환 후 `docker-compose -f ... --project-name ink-backend-api up -d --force-recreate` | 약 16초 후 `/api/test` 200, DB 커넥션 8개(풀 크기 그대로) |
| 배포 후 점검 | `preflight.sh --smoke` | 통과(인증서 `[WARN]` 1건은 리허설이라 정상) |
| 주요 API | JWT 를 만들어 GET 24개 호출 | 22개 200, 2개 404(테스트 데이터에 해당 답글이 없음). 응답 12~140ms |

리허설과 실제의 차이(실제 서버에서 따로 확인할 것):

- 스왑·sysctl·timedatectl·systemctl 은 호스트에 영향이 가지 않게 가짜 명령으로 바꿔 돌렸다. 실제 스왑 생성과 systemd 기동은 확인하지 않았다.
- DB 는 Supabase 가 아니라 devpc 의 로컬 테스트 Postgres(`ink_pgtest_postgres`, 운영 데이터 사본)를 썼다. 운영 Supabase 커넥션 한도를 건드리지 않기 위해서다.
- Let's Encrypt 발급은 하지 않았다(리허설용 Traefik 설정에서 `certificatesResolvers` 를 지웠다). 실제 발급은 DNS 전환 후 5절 3번에서 확인한다.
- 2GB 메모리 환경은 흉내 내지 않았다(리허설 호스트 RAM 19GB).

## 파일

| 파일 | 용도 |
|---|---|
| `bootstrap.sh` | 새 Ubuntu 서버 초기 구성(스왑, Docker, `docker-compose` 호환 명령, 배포 디렉터리, 네트워크). 멱등 |
| `preflight.sh` | 배포 전 점검(기본) / 배포 후 점검(`--smoke`). 읽기 전용 |
| `docker-compose-traefik.yml`, `traefik-config.yaml` | 새 서버용 Traefik(대시보드 127.0.0.1 한정, 로그 INFO) |
| `supabase.env.example` | `supabase.env` 형식 |
