# ink 앱 서버(API + 어드민) AWS Lightsail 이전

작성: 2026-12-14(HKP-129), 개정: 2026-12-14(HKP-134 사용자 결정 반영, HKP-173 생성 절차 스크립트화).
`HANDOFF.md` Next Steps 3번(컨테이너 이전)의 절차서다. `HANDOFF.md` 는 저장소에 올라가지 않으므로, 이전을 이어 가는 데 필요한 내용은 이 문서에도 둔다(바로 아래 "현재 상태").

## 현재 상태 (2026-12-14): AWS 생성 보류

- 사용자 결정(HKP-128): **지금은 AWS 리소스를 만들지 않는다.** 다음 서비스 단계에서 바로 이전할 수 있게 절차를 스크립트(`lightsail-create.sh`, `lightsail-destroy.sh`)로 만들어 두었다(HKP-173).
- 조회한 실제 가격이 월 $12 와 다르면 만들지 않고 멈춘 뒤 실제 가격을 보고한다(스크립트가 끝 코드 3 으로 멈춘다).
- IAM 사용자는 아직 없다. 이전할 때 `ink-lightsail-deployer` 를 새로 만든다(2-1절). 되돌리기(삭제) 권한을 넣을지는 **이전할 때 정할 것**.
- 이전을 시작할 때 다시 받을 승인: ① 생성과 비용(조회한 가격 포함) ② 삭제(되돌리기 권한·실행) ③ DNS 전환 ④ GitHub `*_APP` 시크릿·변수 추가 ⑤ 브랜치 push·PR·병합.
- 확인하지 못한 것: 서울 리전 실제 가격, 부가세, 실제 Lightsail 서버에서의 동작(user-data·스왑·systemd), Let's Encrypt 발급.
- 이전이 끝난 뒤 정리: devpc 의 push 용 deploy key 삭제, 저장소 `remote.origin.pushurl`·`core.sshCommand` 설정 되돌리기, IAM 액세스 키 비활성화·삭제.

## 결정 사항 (2026-12-14, 사용자)

| # | 항목 | 결정 |
|---|---|---|
| 1 | 호스팅 | **Lightsail 2GB, 서울(ap-northeast-2)**. DB 는 Supabase 그대로 |
| 2 | 옮길 범위 | **API(`ink_backend_api`) + 어드민(`ink_backend_admin`) 함께**. 스케줄러는 홈서버에 남긴다(MySQL 사용, 별도 과제) |
| 3 | AWS 작업 주체 | Senior Engineer(에이전트). 단 devpc 에 `aws` CLI·자격증명이 먼저 있어야 하고, 만들기 전에 명령·비용을 다시 승인받는다 |
| 4 | 인증서 | 새 서버에서 **새로 발급**(Let's Encrypt HTTP-01). 홈서버 `acme.json` 은 옮기지 않는다 |
| 5 | 순서 | **PR #66 병합 → 홈서버에서 확인 → 이전** |

채택하지 않은 것: EC2(t3.small 등), Lightsail 관리형 DB·RDS, API 만 이전, 홈서버 `acme.json` 복사, 콘솔 수동 생성(절차는 2절 끝에 참고로만 남김).

## 0. 전제와 확인한 사실

| 항목 | 내용 | 근거 |
|---|---|---|
| 상태 | API·어드민 모두 무상태. 업로드 이미지는 S3(`mureng`, CloudFront `ink-media.hkpark.net`) | `S3FileUploader`, 운영 컨테이너 마운트 |
| 서버에 필요한 파일 | `supabase.env`, `letsencrypt/acme.json`, Traefik 설정, CI 가 복사하는 compose 2개 | `deployment/docker-compose-{api,admin}-dev.yml`, 워크플로 |
| 이미지 | `docker.io/hygoogi/ink-{api,admin}:<sha7>`, **amd64 전용**, 각 약 780MB | `docker image inspect` |
| 메모리(운영, 2026-12-14 측정) | API: RSS 741MB, 힙 사용 267MB(young 포함), Metaspace 97MB, 스레드 43 / 어드민: RSS 629MB, 힙 사용 126MB, Metaspace 88MB, 스레드 41. 둘 다 힙 최대값 미지정(호스트 19GB → 4.9GB) | `docker stats`, `jcmd 1 GC.heap_info`, `VM.flags` |
| DB | Supabase Session pooler `aws-0-ap-northeast-2.pooler.supabase.com:5432`. Free(Nano) 기본 Pool Size **15**, 풀러 최대 클라이언트 200, DB 최대 연결 60 | [Supabase Compute and Disk](https://supabase.com/docs/guides/platform/compute-and-disk) |
| CI | `docker-compose`(v1 이름)를 SSH 로 호출. API·어드민 워크플로는 `*_APP` 시크릿/변수가 있으면 그것을, 없으면 공용 `SSH_*`/`PATH_TO_REMOTE` 를 쓴다 | `.github/workflows/test-and-deploy-{api,admin}-dev.yaml` |

### 힙 크기 (compose 의 `JAVA_TOOL_OPTIONS`)

| 앱 | 설정 | 근거 |
|---|---|---|
| API | `-Xmx512m -XX:MaxMetaspaceSize=192m -XX:+ExitOnOutOfMemoryError` | 힙 사용 267MB(young 쓰레기 포함)의 약 1.9배. 예상 RSS 상한 ≈ 512 + Metaspace 100 + 코드 캐시·GC·스레드 약 150 = 약 760MB |
| 어드민 | `-Xmx256m -XX:MaxMetaspaceSize=192m -XX:+ExitOnOutOfMemoryError` | 힙 사용 126MB 의 약 2배. 예상 RSS 상한 약 470MB |

합계 예상: API 760 + 어드민 470 + Traefik 약 50~110 + OS·dockerd 약 300 = **약 1.6GB / 2GB**. 넘치면 `bootstrap.sh` 의 스왑 2GB 가 받는다.
`ExitOnOutOfMemoryError` 는 힙이 모자라면 컨테이너를 끝내 `restart: always` 로 다시 뜨게 한다(반쯤 죽은 채로 남지 않게).
같은 compose 를 홈서버도 쓰므로 이 브랜치가 병합되면 홈서버에도 같은 상한이 걸린다(지금 사용량으로 충분).

### DB 연결 풀 (compose 의 `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE`)

| | 이전(PR #66) | 지금 |
|---|---|---|
| API | 8 | **4** |
| 어드민 | 3 | **2** |
| 서버 하나 | 11 | **6** |
| 이전 중 홈서버 + AWS 동시 | 22 (한도 15 초과) | **12** (여유 3: CI Liquibase 1, psql 등) |

- Hikari 는 `minimumIdle` 기본값이 최대값과 같아 연결을 늘 쥐고 있다. 그래서 "최대값 합 ≤ 15" 로 맞췄다.
- API 4 는 2 vCPU 서버 기준 Hikari 권장식(코어 × 2 + 1 ≈ 5)에 가깝고, 쿼리 왕복이 수 ms 라 테스트 앱 트래픽에 충분하다.
- **전제: 이 브랜치가 `main` 에 병합되어 홈서버도 4/2 로 다시 배포된 뒤에 AWS 를 띄운다.** 홈서버가 PR #66 값(8/3)인 채로 AWS(6)를 띄우면 17 로 한도를 넘는다.
- 스케줄러는 MySQL 을 쓰므로 Supabase 연결에 들어가지 않는다.

### GitHub 시크릿 구성: `*_APP`

공용 `SSH_HOST` 등은 API·어드민·스케줄러·Traefik 워크플로가 함께 쓴다. 스케줄러와 홈 Traefik 은 홈서버에 남으므로 공용 값은 그대로 두고, **API·어드민 워크플로만 쓰는 `*_APP` 값**을 추가한다(HKP-129 의 `*_API` 를 범위에 맞게 이름을 바꿨다. `*_API` 는 설정된 적이 없다).

| 추가할 값 | 종류 | 없을 때 쓰는 공용 값 | 새 서버 값 |
|---|---|---|---|
| `SSH_HOST_APP` | secret | `SSH_HOST` | 고정 IP |
| `SSH_PORT_APP` | secret | `SSH_PORT` | `22` |
| `SSH_USERNAME_APP` | secret | `SSH_USERNAME` | `ubuntu` |
| `SSH_PRIVATE_KEY_APP` | secret | `SSH_PRIVATE_KEY` | 생략 가능(같은 CI 키의 공개키를 새 서버 `authorized_keys` 에 넣으면) |
| `PATH_TO_REMOTE_APP` | variable | `PATH_TO_REMOTE` | `/data/docker-images/ink` |

값을 추가하지 않으면 동작은 지금과 같다(홈서버로 배포). 원복은 `*_APP` 값만 지우면 된다.

## 1. 순서 한눈에

1. PR #66 병합 → 홈서버 배포·확인 (결정 5)
2. 이 브랜치(`feature/aws-api-migration-prep`) PR 병합 → 홈서버에 풀 4/2·힙 상한 배포·확인
3. 사용자: devpc 에 `aws` CLI·IAM 사용자·자격증명·SSH 키 준비 (2-1절)
4. 에이전트: `lightsail-create.sh` 미리 보기 결과(계정, 가격)로 생성·비용 재승인 → `--apply` (2-2절)
5. 서버 준비(3절) → Traefik 기동 → `*_APP` 설정 → API·어드민 CI 배포(4절)
6. DNS 전환(두 도메인), 인증서 발급 확인, 홈서버 API·어드민 정지(5절)

## 2. Lightsail 생성 (aws CLI)

### 2-1. 사용자가 준비할 것 (devpc)

2026-12-14 확인: devpc 에 `aws` 명령이 없고(`command -v aws` 결과 없음) `~/.aws` 도 없다.

1. **CLI v2 설치** (sudo 없이 사용자 디렉터리에):
   ```bash
   cd /tmp && curl -fsSLo awscliv2.zip https://awscli.amazonaws.com/awscli-exe-linux-x86_64.zip
   unzip -q awscliv2.zip && ./aws/install -i ~/.local/aws-cli -b ~/.local/bin
   ~/.local/bin/aws --version
   ```
   (`sudo ./aws/install` 로 `/usr/local/bin/aws` 에 깔아도 된다. 에이전트가 찾을 수 있게 둘 중 하나로.)
2. **IAM 사용자** `ink-lightsail-deployer` 를 **새로 만들고**(2026-12-14 현재 없음) 아래 인라인 정책만 붙인다(콘솔 로그인 없음). Lightsail 은 대부분 작업에 리소스 단위 제한을 지원하지 않아 `Resource: "*"` 다.
   ```json
   {
     "Version": "2012-10-17",
     "Statement": [
       {
         "Sid": "Read",
         "Effect": "Allow",
         "Action": [
           "lightsail:GetRegions", "lightsail:GetBundles", "lightsail:GetBlueprints",
           "lightsail:GetInstance", "lightsail:GetInstances", "lightsail:GetInstanceState",
           "lightsail:GetInstancePortStates", "lightsail:GetStaticIp", "lightsail:GetStaticIps",
           "lightsail:GetKeyPair", "lightsail:GetKeyPairs", "lightsail:GetOperation", "lightsail:GetOperations"
         ],
         "Resource": "*"
       },
       {
         "Sid": "Create",
         "Effect": "Allow",
         "Action": [
           "lightsail:ImportKeyPair", "lightsail:CreateInstances", "lightsail:TagResource",
           "lightsail:AllocateStaticIp", "lightsail:AttachStaticIp", "lightsail:PutInstancePublicPorts"
         ],
         "Resource": "*"
       },
       {
         "Sid": "Rollback",
         "Effect": "Allow",
         "Action": [
           "lightsail:DetachStaticIp", "lightsail:ReleaseStaticIp",
           "lightsail:DeleteInstance", "lightsail:DeleteKeyPair"
         ],
         "Resource": "*"
       }
     ]
   }
   ```
   - `Rollback` 묶음은 되돌리기(`lightsail-destroy.sh`)용이다. **넣을지는 이전할 때 정할 것**(미정). 빼면 에이전트는 지우지 못하고(`destroy --apply` 가 권한 오류로 멈춤), 되돌리기는 사람이 콘솔에서 한다.
   - `Read` 의 `GetInstancePortStates` 는 스크립트가 방화벽을 바꾸기 전에 기존 상태를 기록하는 데 쓴다. `sts:GetCallerIdentity` 는 권한 없이 항상 허용된다.
   - Route 53, IAM, EC2, S3 권한은 주지 않는다(DNS 는 사람이 바꾼다).
   - 이전이 끝나면 액세스 키를 비활성화하거나 지운다.
3. **자격증명 두기**: 액세스 키를 만들어 devpc 에서
   ```bash
   aws configure --profile ink-lightsail   # 리전 ap-northeast-2, 출력 json
   chmod 600 ~/.aws/credentials ~/.aws/config
   ```
   **주의**: 에이전트는 다른 `HOME` 에서 실행되어 `~/.aws`·`~/.ssh` 를 기본으로 보지 못한다. 에이전트에게 맡길 때 task 지시에 자격증명 **파일 경로**를 적는다(키 값은 적지 않는다):
   `AWS_SHARED_CREDENTIALS_FILE=<사용자 홈>/.aws/credentials`, `AWS_CONFIG_FILE=<사용자 홈>/.aws/config`, `AWS_PROFILE=ink-lightsail`, `SSH_PUBLIC_KEY=<사용자 홈>/.ssh/ink-lightsail.pub`, 그리고 `aws` 를 사용자 디렉터리에 깔았다면 `PATH=<사용자 홈>/.local/bin:$PATH`.
4. **SSH 키**(서버 접속용, 둘 중 선택): devpc 의 기존 공개키를 쓰거나 전용 키를 만든다.
   ```bash
   ssh-keygen -t ed25519 -f ~/.ssh/ink-lightsail -C ink-lightsail   # 암호 설정 권장
   ```

### 2-2. 생성 스크립트 (HKP-173)

`lightsail-create.sh` 가 아래 표의 0~9번을 순서대로 한다. **기본은 미리 보기**(조회만 하고 실행할 명령을 출력, 아무것도 만들지 않음)이고, 실제 생성은 `--apply` 를 줬을 때만 한다.

```bash
# 에이전트처럼 HOME 이 다른 환경이면 경로를 함께 준다(값 대신 파일 경로)
export AWS_SHARED_CREDENTIALS_FILE=<사용자 홈>/.aws/credentials AWS_CONFIG_FILE=<사용자 홈>/.aws/config
export AWS_PROFILE=ink-lightsail SSH_PUBLIC_KEY=<사용자 홈>/.ssh/ink-lightsail.pub

bash deployment/aws/lightsail-create.sh --offline     # aws 없이 명령 순서만(CLI 준비 전)
bash deployment/aws/lightsail-create.sh               # 미리 보기: 계정·AZ·요금제 가격·이미지·기존 리소스 조회 + 실행할 명령
bash deployment/aws/lightsail-create.sh --apply       # 실제 생성. 인스턴스 이름을 입력해 확인
bash deployment/aws/lightsail-create.sh --apply --yes # 확인 입력 없이(승인 받은 뒤 에이전트가 실행)

bash deployment/aws/lightsail-destroy.sh              # 되돌리기 미리 보기: 지울 대상 이름과 명령
bash deployment/aws/lightsail-destroy.sh --apply      # 대상을 보여 주고 인스턴스 이름을 입력받은 뒤 지움(--keep-ip/--keep-instance/--keep-key)

bash deployment/aws/tests/test-lightsail.sh           # 가짜 aws 로 두 스크립트 시험(AWS 호출 없음)
```

| 변수(기본값) | 뜻 |
|---|---|
| `AWS_REGION`(`ap-northeast-2`), `AZ`(`${AWS_REGION}a`) | 리전, 가용 영역 |
| `INSTANCE_NAME`(`ink-app-1`), `STATIC_IP_NAME`(`ink-app-ip`), `KEY_PAIR_NAME`(`ink-lightsail-key`) | 리소스 이름 |
| `SSH_PUBLIC_KEY`(`$HOME/.ssh/ink-lightsail.pub`) | 가져올 공개키 |
| `BUNDLE_ID`(`small_3_0`), `BUNDLE_RAM_GB`(`2.0`), `BLUEPRINT_ID`(`ubuntu_24_04`) | 요금제, 메모리 기대값, OS 이미지 |
| `EXPECTED_PRICE`(`12.0`) 또는 `--expected-price` | 월 기대 가격(USD). **조회 가격과 다르면 아무것도 만들지 않고 실제 가격을 출력한 뒤 끝 코드 3** |
| `STATE_DIR`(`~/.local/state/ink-lightsail`) | 방화벽 바꾸기 전 포트 상태 JSON 기록 위치 |
| `WAIT_TRIES`(40), `WAIT_INTERVAL`(15) | running 대기 횟수·간격(초) |

동작 원칙:

- 이미 있는 리소스는 덮어쓰지 않고 건너뛴다(다시 실행해도 안전). 일부만 만들어진 상태에서 다시 실행하면 남은 단계만 한다.
- 예상과 다른 기존 상태면 손대지 않고 멈춘다(끝 코드 5): 같은 이름 인스턴스의 요금제·이미지·AZ 가 다를 때, 고정 IP 가 다른 인스턴스에 붙어 있을 때.
- 조회가 `NotFound` 가 아닌 오류(권한 없음 등)로 실패하면 "없음"으로 치지 않고 멈춘다.
- 방화벽을 바꾸기 전에 `get-instance-port-states` 결과를 `STATE_DIR/ports-before-<인스턴스>-<시각>.json` 에 남긴다. 이미 22·80·443 만 열려 있으면 바꾸지 않는다.
- 되돌리기는 고정 IP 분리 → 반납 → 인스턴스 삭제 → 키 삭제 순서. 다른 인스턴스에 붙은 고정 IP 는 건드리지 않는다. 확인 입력을 건너뛰는 옵션은 일부러 두지 않았다.
- 끝 코드: 0 정상, 1 오류, 2 사용법, 3 가격·요금제·이미지·AZ 불일치, 4 확인 입력 거절, 5 기존 리소스가 예상과 다름.
- 시험(2026-12-14, HKP-173): `bash -n`, `shellcheck`(koalaman/shellcheck-alpine:stable 컨테이너) 통과. `tests/test-lightsail.sh` 45개 항목 통과(미리 보기, 정상 생성, 가격 불일치, 확인 거절, 재실행, 일부만 있음, 설정 다른 인스턴스, 다른 인스턴스의 IP, 조회 권한 오류, 되돌리기 미리 보기·거절·부분·재실행). **실제 AWS 로는 돌려 보지 않았다.**

### 2-3. 생성 명령 (스크립트가 하는 일, 손으로 할 때 참고)

공통 환경:
```bash
export AWS_PROFILE=ink-lightsail AWS_REGION=ap-northeast-2
NAME=ink-app-1 IPNAME=ink-app-ip KEYNAME=ink-lightsail-key AZ=ap-northeast-2a
```

| # | 명령 | 영향 | 되돌리기 |
|---|---|---|---|
| 0 | `aws sts get-caller-identity --query Account` | 읽기. 어느 계정인지 확인(계정 ID 만) | - |
| 0 | `aws lightsail get-regions --include-availability-zones --query "regions[?name=='ap-northeast-2'].availabilityZones[].zoneName"` | 읽기. AZ 확인 | - |
| 0 | `aws lightsail get-bundles --query "bundles[?ramSizeInGb==\`2.0\` && contains(supportedPlatforms,'LINUX_UNIX') && isActive].[bundleId,price,cpuCount,diskSizeInGb,transferPerMonthInGb,publicIpv4AddressCount]" --output table` | 읽기. 2GB 번들 ID 와 **서울 가격** 확인. 예상 `small_3_0`, 12.0 | - |
| 0 | `aws lightsail get-blueprints --query "blueprints[?starts_with(blueprintId,'ubuntu') && isActive].[blueprintId,version]" --output table` | 읽기. 예상 `ubuntu_24_04` | - |
| 1 | `aws lightsail import-key-pair --key-pair-name $KEYNAME --public-key-base64 "$(cat ~/.ssh/ink-lightsail.pub)"` | 공개키 등록. 비용 없음 | `aws lightsail delete-key-pair --key-pair-name $KEYNAME` |
| 2 | `bash deployment/aws/make-userdata.sh > /tmp/ink-userdata.sh` | 로컬 파일 생성(약 4.5KB) | `rm /tmp/ink-userdata.sh` |
| 3 | `aws lightsail create-instances --instance-names $NAME --availability-zone $AZ --blueprint-id ubuntu_24_04 --bundle-id small_3_0 --key-pair-name $KEYNAME --ip-address-type ipv4 --user-data file:///tmp/ink-userdata.sh --tags key=project,value=ink` | **과금 시작**(월 $12, 시간 단위). 첫 부팅 때 `bootstrap.sh` 가 돈다(스왑, Docker, 디렉터리) | `aws lightsail delete-instance --instance-name $NAME` (디스크까지 지워짐, 되살릴 수 없음) |
| 4 | `aws lightsail get-instance-state --instance-name $NAME` 를 `running` 까지 반복 | 읽기 | - |
| 5 | `aws lightsail allocate-static-ip --static-ip-name $IPNAME` | 고정 IP 확보. **붙이지 않은 채 1시간 넘으면 시간당 $0.005** | `aws lightsail release-static-ip --static-ip-name $IPNAME` (IP 를 잃음) |
| 6 | `aws lightsail attach-static-ip --static-ip-name $IPNAME --instance-name $NAME` | 인스턴스 공인 IP 가 고정 IP 로 바뀜. 붙어 있는 동안 무료 | `aws lightsail detach-static-ip --static-ip-name $IPNAME` (뒤이어 5번 되돌리기를 하지 않으면 과금) |
| 7 | `aws lightsail get-static-ip --static-ip-name $IPNAME --query staticIp.ipAddress --output text` | 읽기. 이후 DNS·시크릿에 쓸 IP | - |
| 8 | `aws lightsail get-instance-port-states --instance-name $NAME` | 읽기. 기본 열린 포트 기록(되돌리기용) | - |
| 9 | `aws lightsail put-instance-public-ports --instance-name $NAME --port-infos fromPort=22,toPort=22,protocol=tcp fromPort=80,toPort=80,protocol=tcp fromPort=443,toPort=443,protocol=tcp` | 방화벽을 **이 세 포트로 교체**(나머지는 닫힘). 22 는 CI 러너 IP 가 고정이 아니라 전체 허용(키 인증만) | 8번에서 기록한 목록으로 `put-instance-public-ports` 를 다시 실행 |
| 10 | `ssh -i ~/.ssh/ink-lightsail ubuntu@<IP> 'tail -5 /var/log/ink-bootstrap.log; docker --version; free -m'` | 읽기. bootstrap 성공 확인 | - |

- 전부 되돌리는 순서: 6 → 5 → 3 → 1 의 되돌리기 명령. 남는 비용은 지운 시점까지의 시간 요금뿐이다.
- `--user-data` 를 `bootstrap.sh` 원본으로 주지 않는 이유: Lightsail 은 launch script 를 자체 스크립트와 합쳐 `sh` 로 돌릴 수 있다. `make-userdata.sh` 가 sh 에서도 안전한 래퍼를 만든다.
- 자동 스냅샷 애드온은 켜지 않는다(추가 비용, 서버가 무상태라 필요 없음).
- (참고, 채택 안 함) 콘솔로 만들 때도 값은 같다: 서울, Linux/Unix, OS Only Ubuntu 24.04, 2GB, launch script 에 `/tmp/ink-userdata.sh` 내용, 고정 IP 붙이기, Networking 에서 22·80·443.

### 2-4. 비용 (2026-12-14 확인)

| 항목 | 월 비용 | 출처 |
|---|---|---|
| Lightsail Linux 2GB(IPv4 포함): 2 vCPU, 60GB SSD, 전송 3TB | **$12** | [Lightsail 요금](https://aws.amazon.com/lightsail/pricing/) |
| 고정 IP(인스턴스에 붙어 있을 때) | $0 | 같은 페이지 "Included in all Lightsail plans", [과금 FAQ](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-frequently-asked-questions-faq-billing-and-account-management.html) |
| 고정 IP(붙지 않고 1시간 초과) | $0.005/시간(30일 약 $3.6) | 과금 FAQ |
| 전송량 3TB 초과, 스냅샷 | 사용 시만 | 요금 페이지 |
| Supabase | $0(Free 유지) | - |
| Route 53 | 변동 없음(기존 호스팅 영역) | - |

- 요금 페이지는 리전별 가격을 따로 적지 않는다. **서울 가격은 페이지에서 직접 확인하지 못했다**. 생성 전 `lightsail-create.sh` 미리 보기의 요금제 가격(2-3의 0번 `get-bundles` 의 `price`)으로 확인한다.
- 한국 계정이면 부가세 10% 가 붙는다(확인 못 함, 계정 청구 설정에 따름).

## 3. 서버 준비 (SSH)

```bash
# devpc 에서
scp -i ~/.ssh/ink-lightsail -r deployment/aws ubuntu@<IP>:~/ink-aws

# 서버에서
sudo tail -5 /var/log/ink-bootstrap.log    # user-data 로 돌지 않았으면: sudo bash ~/ink-aws/bootstrap.sh
exit; ssh ubuntu@<IP>                       # docker 그룹 반영을 위해 재접속

cd /data/docker-images/ink
cp ~/ink-aws/docker-compose-traefik.yml ~/ink-aws/traefik-config.yaml .
install -m 600 /dev/null supabase.env && vi supabase.env   # 값은 홈서버 /data/docker-images/ink/supabase.env 와 동일
```

CI 배포 공개키를 `~/.ssh/authorized_keys` 에 추가한다. 홈서버 `~/.ssh/authorized_keys` 의 CI 키 줄을 그대로 옮긴다(공개키라 비밀값이 아니다).

```bash
bash ~/ink-aws/preflight.sh       # 모든 항목 [OK]
```

## 4. 첫 기동 (DNS 전환 전)

전제: 1절의 1·2번 완료(홈서버가 풀 4/2 로 돌고 있음).

```bash
cd /data/docker-images/ink
docker compose -f docker-compose-traefik.yml --project-name traefik up -d
```

API·어드민은 CI 로 배포한다:

1. GitHub 에 `*_APP` 시크릿·변수(0절 표)를 추가한다. **이 순간부터 API·어드민 배포는 새 서버로 간다.**
2. "Test and Deploy with Noti - Api - Dev", "Test and Deploy with Noti - Admin - Dev" 를 `workflow_dispatch` 로 하나씩 실행.
3. 서버에서:
   ```bash
   bash ~/ink-aws/preflight.sh --smoke   # API·어드민 컨테이너, 직접 호출, Traefik 경유(--resolve), 메모리
   ```
   인증서 `[WARN]` 은 DNS 전환 전이라 정상이다.

이 시점의 Supabase 연결: 홈 6 + AWS 6 = 12 / 15.

## 5. 전환 (사람)

1. Route 53 에서 `dev.hkpark.net`, `admindev.hkpark.net` TTL 을 미리 60초로 낮춘다(전환 하루 전 권장).
2. 두 A 레코드를 고정 IP 로 바꾼다.
3. 새 서버 Traefik 이 인증서를 새로 받는지 확인(결정 4): `docker logs traefik-traefik-1 2>&1 | grep -i -E 'acme|certificate'`, 이어서 `preflight.sh --smoke` 의 TLS 항목이 `[OK]` 인지. 전파 중 1~2분은 인증서 오류가 날 수 있다.
4. 외부에서 `curl https://dev.hkpark.net/api/test` 200, `https://admindev.hkpark.net` 로그인 화면.
5. 홈서버 API·어드민을 내린다:
   ```bash
   cd /data/docker-images/ink
   docker compose -p ink-backend-api -f docker-compose-api-dev.yml down
   docker compose -p ink-backend-admin -f docker-compose-admin-dev.yml down
   ```
   홈 Traefik(`ink-traefik-1`)과 스케줄러·MySQL 은 그대로 둔다.
6. 앱에서 로그인·글 작성·이미지 업로드, 어드민 로그인을 한 번씩 해 본다.

## 6. 원복

1. Route 53 두 A 레코드를 홈서버 공인 IP(58.236.41.91)로 되돌린다.
2. 홈서버에서 다시 띄운다:
   ```bash
   cd /data/docker-images/ink
   docker compose -p ink-backend-api -f docker-compose-api-dev.yml up -d
   docker compose -p ink-backend-admin -f docker-compose-admin-dev.yml up -d
   ```
3. GitHub `*_APP` 시크릿·변수를 지운다(배포가 다시 홈서버로 간다).
4. 홈서버 Traefik 은 기존 `acme.json` 을 그대로 갖고 있어 인증서 문제가 없다.
5. AWS 리소스는 `lightsail-destroy.sh`(2-2절)로 지운다(필요할 때, 삭제 승인 후).

DB 는 양쪽 모두 Supabase 라 데이터 손실은 없다.

## 7. 남은 위험

- `logback-spring.xml` 의 `AwsLogsAppender`(CloudWatch, ERROR 만)는 자격 증명이 없으면 전송하지 않는다. 지금 홈서버도 같다. Lightsail 에는 IAM 역할을 붙일 수 없어 이전 후에도 같다.
- Supabase Free 는 일주일가량 요청이 없으면 일시 정지된다(이전과 무관).
- 디스크: 이미지 2개(각 약 780MB)가 배포마다 새 태그로 쌓인다. `docker image prune -a` 를 주기적으로(60GB 라 급하지 않음).
- 2GB 에서 두 JVM 기동이 겹치면 CPU·메모리가 순간적으로 몰린다. CI 두 워크플로를 동시에 돌리지 말고 하나씩 실행한다.

## 8. 로컬 리허설 결과

AWS 에 아무것도 만들지 않고, devpc 에서 "새 서버"를 흉내 낸 컨테이너로 절차를 돌렸다.

### 8-1. HKP-129 (API 만, 2026-12-14)

| 단계 | 결과 |
|---|---|
| 이미지 빌드 | 테스트 ink-core 103 / ink-api 132(3 skip) 통과. jar 에 `postgresql-42.2.20.jar` 포함 |
| `bootstrap.sh` 2회 | 성공(멱등) |
| `preflight.sh` | supabase.env 전 `[FAIL]` 1건(의도), 후 전부 `[OK]` |
| Traefik + API(CI 와 같은 envsubst 방식) | `/api/test` 200, `--smoke` 통과, 인증 GET 24개 중 22개 200(2개 데이터 없음 404) |

### 8-2. HKP-134 (API + 어드민, 2026-12-14)

"새 서버" 컨테이너는 특권 `ubuntu:24.04` 에 **`--memory 2g`** 를 걸어 2GB 를 흉내 냈다(cgroup v2 라 안쪽 dockerd·컨테이너까지 이 한도에 묶인다). `/var/lib/docker` 는 별도 볼륨(overlay 안 overlay 는 안 됨).

| 단계 | 방법 | 결과 |
|---|---|---|
| 테스트·빌드 | 브랜치 사본을 `gradle:6.8.3-jdk11` 에서 `:ink-core:test :ink-api:test :ink-api:bootJar :ink-admin:test :ink-admin:bootJar` | 성공(3분 7초). ink-core 103, ink-api 132(3 skip), ink-admin 64(13 skip), 실패 0. 두 jar 모두 `postgresql-42.2.20.jar` 포함 |
| 이미지 | `ink-api/Dockerfile`, `ink-admin/Dockerfile` | `ink-api:hkp134` 780MB, `ink-admin:hkp134` 785MB, 둘 다 amd64 |
| user-data | `make-userdata.sh` 출력(4.5KB)을 **`sh`(dash)** 로 실행 | 성공. `/root/ink-bootstrap.sh` 생성, `/var/log/ink-bootstrap.log` 에 완료 기록 |
| 멱등 | `bash /root/ink-bootstrap.sh` 재실행 | 성공 |
| 배포 전 점검 | `preflight.sh` | supabase.env 전 `[FAIL]`(의도), 후 통과(CI 키 `[WARN]` 1건) |
| Traefik + API + 어드민 | CI 와 같게 `envsubst` 로 compose 치환 후 `docker-compose -f ... --project-name ... up -d --force-recreate` 를 API → 어드민 순서로 | API `/api/test` 200 까지 약 28초, 어드민 `/` 302 까지 약 22초 |
| JVM 설정 | `jcmd 1 VM.flags` | API `MaxHeapSize=512m`, 어드민 `256m`, 둘 다 `MaxMetaspaceSize=192m`, `ExitOnOutOfMemoryError` 적용 |
| 배포 후 점검 | `preflight.sh --smoke` | 통과. 두 컨테이너 running, 직접·Traefik 경유(`--resolve`) API 200 / 어드민 302, ERROR 로그 없음. 인증서 `[WARN]` 은 리허설이라 정상 |
| DB 연결 수 | 테스트 Postgres `pg_stat_activity` | 이 서버에서 **6개**(API 4 + 어드민 2) |
| 주요 API | JWT 로 GET 25개 | 21개 200, 4개 404(테스트 데이터에 member 1·reply 1 이 없음) |
| 부하 | GET 25개 묶음을 8개 동시 × 5회(1,000건, 15초) | 200 829, 404 160, 500 11. 500 은 전부 `/api/today-question/refresh` 의 업무 규칙("질문 새로 고침에 실패") 이고 연결 풀 대기·타임아웃은 없었다. 지연 p50 78ms, p95 225ms, 최대 372ms |
| 메모리(부하 후) | 프로세스 RSS, cgroup `memory.stat` | API 582MB, 어드민 457MB, Traefik 90MB, dockerd+containerd 약 160MB. 익명 메모리 합 1.07GiB / 2GiB, 스왑 사용 0.1MB. 나머지는 파일 캐시 |

메모리는 예상(약 1.6GB)보다 여유가 있다. 실제 서버에서는 OS·sshd·snapd 등 약 200~300MB 가 더 든다.

리허설과 실제의 차이(실제 서버에서 따로 확인할 것):

- 스왑·sysctl·timedatectl·systemctl 은 호스트에 영향이 가지 않게 가짜 명령으로 바꿔 돌렸다. 실제 스왑 생성과 systemd 기동은 확인하지 않았다.
- DB 는 Supabase 가 아니라 devpc 의 로컬 테스트 Postgres(`ink_pgtest_postgres`)를 썼다. 운영 Supabase 연결 한도를 건드리지 않기 위해서다.
- Let's Encrypt 발급은 하지 않았다. 실제 발급은 DNS 전환 후 5절 3번에서 확인한다.
- Lightsail 이 user-data 를 실제로 어떻게 실행하는지는 확인하지 못했다(래퍼를 `sh` 로 돌려 흉내만 냈다).
- 컨테이너 안의 `/proc/meminfo` 는 호스트(19GB) 값이라 `preflight.sh` 의 메모리·스왑 항목은 리허설에서 의미가 없었다. 2GB 판단은 cgroup 값으로 했다.
- 테스트 DB 는 연결 한도가 넉넉해, Supabase 풀러 15 한도에서의 동작은 실제 이전 때 `pg_stat_activity` 로 다시 본다.

## 파일

| 파일 | 용도 |
|---|---|
| `bootstrap.sh` | 새 Ubuntu 서버 초기 구성(스왑, Docker, `docker-compose` 호환 명령, 배포 디렉터리, 네트워크). 멱등 |
| `make-userdata.sh` | `bootstrap.sh` 를 Lightsail user-data 용 sh 래퍼로 감싼다 |
| `preflight.sh` | 배포 전 점검(기본) / 배포 후 점검(`--smoke`, API·어드민·메모리). 읽기 전용 |
| `lightsail-create.sh` | Lightsail 키·인스턴스·고정 IP·방화벽 생성. 기본 미리 보기, `--apply` 로 실제 생성, 가격 불일치 시 멈춤 |
| `lightsail-destroy.sh` | 되돌리기(고정 IP 분리·반납, 인스턴스·키 삭제). 기본 미리 보기, `--apply` 는 이름 입력 확인 |
| `lightsail-lib.sh` | 위 두 스크립트의 공통 설정·함수(source 용) |
| `tests/test-lightsail.sh`, `tests/fake-aws` | 가짜 `aws` 로 두 스크립트를 시험한다(AWS 호출 없음) |
| `docker-compose-traefik.yml`, `traefik-config.yaml` | 새 서버용 Traefik(대시보드 127.0.0.1 한정, 로그 INFO). 라우팅은 각 앱 compose 의 라벨로 |
| `supabase.env.example` | `supabase.env` 형식 |
