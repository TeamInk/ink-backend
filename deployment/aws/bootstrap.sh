#!/usr/bin/env bash
# ink 앱 서버(API + 어드민. AWS Lightsail 2GB 서울, Ubuntu 24.04 x86_64) 초기 구성 스크립트.
#
# 사용:
#   - 인스턴스 생성 시 user-data 로 넘기거나(README 2절의 make-userdata.sh 로 감싼 파일을 쓴다. Lightsail 은
#     launch script 를 자체 스크립트 뒤에 붙여 sh 로 돌릴 수 있어, 이 파일을 그대로 넘기면 bash 문법이 깨질 수 있다),
#   - 생성 후 SSH 로 접속해 `sudo bash bootstrap.sh` 로 실행한다. 여러 번 실행해도 안전하다.
#
# 하는 일:
#   1. 스왑 2GB (2GB 인스턴스에서 JVM 2개 + Traefik 기동 시 OOM 방지)
#   2. Docker Engine + compose 플러그인 설치
#   3. CI 워크플로가 호출하는 `docker-compose`(v1 이름) 호환 명령 설치
#   4. 배포 사용자(DEPLOY_USER)를 docker 그룹에 추가
#   5. 배포 디렉터리(REMOTE_DIR)와 letsencrypt/acme.json(600), 공유 네트워크 ink_default 생성
#   6. 타임존 Asia/Seoul
#
# 하지 않는 일(사람이 직접): supabase.env 작성, CI 공개키 등록, DNS 변경, Traefik 기동.
set -euo pipefail

DEPLOY_USER="${DEPLOY_USER:-ubuntu}"
REMOTE_DIR="${REMOTE_DIR:-/data/docker-images/ink}"
SWAP_SIZE_GB="${SWAP_SIZE_GB:-2}"
SHARED_NETWORK="${SHARED_NETWORK:-ink_default}"

if [ "$(id -u)" -ne 0 ]; then
  echo "root 로 실행해야 한다: sudo bash $0" >&2
  exit 1
fi

log() { echo "[bootstrap] $*"; }

# 1. 스왑
if [ ! -f /swapfile ]; then
  log "스왑 파일 ${SWAP_SIZE_GB}G 생성"
  fallocate -l "${SWAP_SIZE_GB}G" /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
fi
if ! grep -q '^/swapfile ' /proc/swaps; then
  log "스왑 켜기"
  swapon /swapfile
else
  log "스왑 이미 켜져 있음"
fi
grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
sysctl -w vm.swappiness=10 >/dev/null
echo 'vm.swappiness=10' > /etc/sysctl.d/99-ink-swap.conf

# 2. Docker
if ! command -v docker >/dev/null 2>&1; then
  log "Docker 설치"
  apt-get update -y
  apt-get install -y ca-certificates curl
  install -m 0755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
  chmod a+r /etc/apt/keyrings/docker.asc
  # shellcheck disable=SC1091
  . /etc/os-release
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu ${VERSION_CODENAME} stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -y
  apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
  systemctl enable --now docker
else
  log "Docker 이미 설치됨: $(docker --version)"
fi

# 컨테이너 로그가 디스크를 채우지 않도록 로테이션
if [ ! -f /etc/docker/daemon.json ]; then
  log "Docker 로그 로테이션 설정"
  mkdir -p /etc/docker
  cat > /etc/docker/daemon.json <<'JSON'
{
  "log-driver": "json-file",
  "log-opts": { "max-size": "20m", "max-file": "5" }
}
JSON
  systemctl restart docker
fi

# 3. `docker-compose` 호환 명령 (.github/workflows/*.yaml 이 `docker-compose -f ...` 를 호출한다)
if ! command -v docker-compose >/dev/null 2>&1; then
  log "docker-compose 호환 명령 설치"
  cat > /usr/local/bin/docker-compose <<'SH'
#!/bin/sh
exec docker compose "$@"
SH
  chmod 755 /usr/local/bin/docker-compose
fi

# 4. 배포 사용자
if id "$DEPLOY_USER" >/dev/null 2>&1; then
  usermod -aG docker "$DEPLOY_USER"
  log "$DEPLOY_USER 를 docker 그룹에 추가"
else
  log "경고: 사용자 $DEPLOY_USER 가 없다. DEPLOY_USER 를 지정해 다시 실행할 것"
fi

# 5. 배포 디렉터리, 인증서 저장소, 네트워크
mkdir -p "$REMOTE_DIR/letsencrypt"
touch "$REMOTE_DIR/letsencrypt/acme.json"
chmod 600 "$REMOTE_DIR/letsencrypt/acme.json"
if id "$DEPLOY_USER" >/dev/null 2>&1; then
  chown -R "$DEPLOY_USER":"$DEPLOY_USER" "$(dirname "$REMOTE_DIR")"
fi
if ! docker network inspect "$SHARED_NETWORK" >/dev/null 2>&1; then
  docker network create "$SHARED_NETWORK"
  log "네트워크 $SHARED_NETWORK 생성"
fi

# 6. 타임존
timedatectl set-timezone Asia/Seoul || true

log "완료. 다음: deployment/aws/README.md 의 '3. 서버 준비' 이후 단계를 진행"
