#!/usr/bin/env bash
# ok/warn/bad 는 항상 0 을 돌려주므로 `A && ok || bad` 가 if-then-else 와 같게 동작한다.
# shellcheck disable=SC2015
# 새 서버 점검 스크립트. 서버에서 배포 사용자로 실행한다(읽기 전용, 아무것도 바꾸지 않는다).
#
#   bash preflight.sh            # 배포 전 점검: Docker, compose, 네트워크, supabase.env, Supabase 접속, 메모리
#   bash preflight.sh --smoke    # 배포 후 점검: 컨테이너 상태와 API·어드민 응답(DNS 변경 전에도 --resolve 로 확인)
#
# 환경 변수: REMOTE_DIR(기본 /data/docker-images/ink), API_HOST(기본 dev.hkpark.net),
#            ADMIN_HOST(기본 admindev.hkpark.net), TRAEFIK_CONTAINER(기본 traefik-traefik-1)
set -uo pipefail

REMOTE_DIR="${REMOTE_DIR:-/data/docker-images/ink}"
API_HOST="${API_HOST:-dev.hkpark.net}"
ADMIN_HOST="${ADMIN_HOST:-admindev.hkpark.net}"
SHARED_NETWORK="${SHARED_NETWORK:-ink_default}"
TRAEFIK_CONTAINER="${TRAEFIK_CONTAINER:-traefik-traefik-1}"
FAIL=0

ok()   { echo "  [OK]   $*"; }
bad()  { echo "  [FAIL] $*"; FAIL=1; }
warn() { echo "  [WARN] $*"; }

pre() {
  echo "== 배포 전 점검"
  command -v docker >/dev/null && docker info >/dev/null 2>&1 \
    && ok "docker 사용 가능 ($(docker --version | cut -d, -f1))" \
    || bad "docker 를 쓸 수 없다(설치 또는 docker 그룹 재로그인 필요)"

  command -v docker-compose >/dev/null \
    && ok "docker-compose 명령 있음(CI 워크플로가 사용)" \
    || bad "docker-compose 명령 없음 → bootstrap.sh 실행"

  docker network inspect "$SHARED_NETWORK" >/dev/null 2>&1 \
    && ok "네트워크 $SHARED_NETWORK 있음" \
    || bad "네트워크 $SHARED_NETWORK 없음"

  local envf="$REMOTE_DIR/supabase.env"
  if [ -f "$envf" ]; then
    local perm; perm=$(stat -c %a "$envf")
    [ "$perm" = "600" ] && ok "supabase.env 권한 600" || warn "supabase.env 권한 $perm (600 권장)"
    for k in SPRING_DATASOURCE_URL SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD SPRING_DATASOURCE_DRIVER_CLASS_NAME; do
      grep -q "^$k=." "$envf" && ok "supabase.env 에 $k 있음" || bad "supabase.env 에 $k 없음"
    done
    local hostport
    hostport=$(grep '^SPRING_DATASOURCE_URL=' "$envf" | sed -E 's#.*://([^/]+)/.*#\1#')
    if [ -n "$hostport" ] && timeout 5 bash -c "</dev/tcp/${hostport%:*}/${hostport##*:}" 2>/dev/null; then
      ok "Supabase 풀러 TCP 접속 가능 ($hostport)"
    else
      bad "Supabase 풀러 TCP 접속 실패 ($hostport)"
    fi
  else
    bad "$envf 없음 (supabase.env.example 참고)"
  fi

  [ -f "$REMOTE_DIR/letsencrypt/acme.json" ] && [ "$(stat -c %a "$REMOTE_DIR/letsencrypt/acme.json")" = "600" ] \
    && ok "letsencrypt/acme.json 권한 600" \
    || bad "letsencrypt/acme.json 이 없거나 권한이 600 이 아니다(Traefik 이 인증서 발급을 거부함)"

  local mem_mb swap_mb
  mem_mb=$(awk '/MemTotal/ {print int($2/1024)}' /proc/meminfo)
  swap_mb=$(awk '/SwapTotal/ {print int($2/1024)}' /proc/meminfo)
  [ "$mem_mb" -ge 1800 ] && ok "메모리 ${mem_mb}MB" || warn "메모리 ${mem_mb}MB (2GB 이상 권장)"
  [ "$swap_mb" -ge 1000 ] && ok "스왑 ${swap_mb}MB" || warn "스왑 ${swap_mb}MB"

  local disk_free
  disk_free=$(df -BG --output=avail / | tail -1 | tr -dc 0-9)
  [ "$disk_free" -ge 10 ] && ok "디스크 여유 ${disk_free}GB" || warn "디스크 여유 ${disk_free}GB"

  [ "$(uname -m)" = "x86_64" ] && ok "아키텍처 x86_64(이미지가 amd64)" || bad "아키텍처 $(uname -m): 이미지가 amd64 전용이다"

  [ -f "$HOME/.ssh/authorized_keys" ] && [ "$(wc -l < "$HOME/.ssh/authorized_keys")" -ge 2 ] \
    && ok "authorized_keys 에 키 2개 이상(CI 배포 키 추가로 보임)" \
    || warn "authorized_keys 에 CI 배포 공개키가 아직 없어 보인다"
}

smoke() {
  echo "== 배포 후 점검"
  for c in "$TRAEFIK_CONTAINER" ink_backend_api ink_backend_admin; do
    local st; st=$(docker inspect -f '{{.State.Status}}' "$c" 2>/dev/null) || st=missing
    [ "$st" = "running" ] && ok "$c running" || bad "$c 상태: $st"
  done

  local code
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 http://127.0.0.1:8000/api/test)
  [ "$code" = "200" ] && ok "컨테이너 직접 호출 /api/test 200" || bad "컨테이너 직접 호출 /api/test → $code"

  # DNS 변경 전에도 이 서버의 Traefik 라우팅을 확인한다(인증서는 아직 없을 수 있어 -k)
  code=$(curl -sk -o /dev/null -w '%{http_code}' --max-time 10 --resolve "$API_HOST:443:127.0.0.1" "https://$API_HOST/api/test")
  [ "$code" = "200" ] && ok "Traefik 경유 https://$API_HOST/api/test 200" || bad "Traefik 경유 → $code"

  # 어드민: 로그인 화면으로 리다이렉트(302)하거나 200 이면 앱이 떠 있는 것이다. 5xx·404·000 이면 실패.
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 http://127.0.0.1:8001/)
  case "$code" in 2??|3??|401) ok "어드민 직접 호출 / → $code" ;; *) bad "어드민 직접 호출 / → $code" ;; esac
  code=$(curl -sk -o /dev/null -w '%{http_code}' --max-time 10 --resolve "$ADMIN_HOST:443:127.0.0.1" "https://$ADMIN_HOST/")
  case "$code" in 2??|3??|401) ok "Traefik 경유 https://$ADMIN_HOST/ → $code" ;; *) bad "Traefik 경유 https://$ADMIN_HOST/ → $code" ;; esac

  if curl -s --max-time 10 --resolve "$API_HOST:443:127.0.0.1" "https://$API_HOST/api/test" -o /dev/null; then
    ok "정상 인증서로 TLS 성공(DNS 가 이 서버를 가리킨 뒤에만 기대)"
  else
    warn "정상 인증서 아님(DNS 변경 전이면 정상, 변경 후라면 Traefik 로그 확인)"
  fi

  local errs c
  for c in ink_backend_api ink_backend_admin; do
    errs=$(docker logs --since 10m "$c" 2>&1 | grep -c '\[ERROR\]' || true)
    [ "$errs" = "0" ] && ok "최근 10분 $c ERROR 로그 없음" || warn "최근 10분 $c ERROR 로그 ${errs}건"
  done

  # 2GB 서버에서 두 JVM 이 함께 도는지: 가용 메모리와 스왑 사용량
  local avail_mb swap_used_mb
  avail_mb=$(awk '/MemAvailable/ {print int($2/1024)}' /proc/meminfo)
  swap_used_mb=$(awk '/SwapTotal/ {t=$2} /SwapFree/ {f=$2} END {print int((t-f)/1024)}' /proc/meminfo)
  [ "$avail_mb" -ge 150 ] && ok "가용 메모리 ${avail_mb}MB" || warn "가용 메모리 ${avail_mb}MB (힙 크기 재검토)"
  [ "$swap_used_mb" -le 512 ] && ok "스왑 사용 ${swap_used_mb}MB" || warn "스왑 사용 ${swap_used_mb}MB (응답 지연 가능)"
  docker stats --no-stream --format '         {{.Name}} {{.MemUsage}}' 2>/dev/null | grep -E 'ink_backend|traefik' || true
}

case "${1:-}" in
  --smoke) smoke ;;
  *) pre ;;
esac

echo
[ "$FAIL" = "0" ] && echo "결과: 통과" || echo "결과: 실패 항목 있음"
exit "$FAIL"
