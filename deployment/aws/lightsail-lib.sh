# shellcheck shell=bash
# 여기서 채우는 상태 변수는 source 한 스크립트가 쓴다.
# shellcheck disable=SC2034
# lightsail-create.sh / lightsail-destroy.sh 가 함께 쓰는 설정과 함수. 직접 실행하지 않는다(source 용).
#
# 설정(환경 변수로 바꾼다. 개인 경로·자격증명 값은 여기에 넣지 않는다):
#   AWS_REGION        리전(기본 ap-northeast-2, 서울)
#   AZ                가용 영역(기본 ${AWS_REGION}a)
#   INSTANCE_NAME     인스턴스 이름(기본 ink-app-1)
#   STATIC_IP_NAME    고정 IP 이름(기본 ink-app-ip)
#   KEY_PAIR_NAME     Lightsail 키 페어 이름(기본 ink-lightsail-key)
#   SSH_PUBLIC_KEY    가져올 SSH 공개키 파일(기본 $HOME/.ssh/ink-lightsail.pub)
#   BUNDLE_ID         요금제 ID(기본 small_3_0 = Linux 2GB, IPv4 포함)
#   BUNDLE_RAM_GB     요금제 메모리 기대값(기본 2.0)
#   BLUEPRINT_ID      OS 이미지(기본 ubuntu_24_04)
#   EXPECTED_PRICE    월 기대 가격 USD(기본 12.0). 조회 가격과 다르면 만들지 않고 멈춘다
#   STATE_DIR         바꾸기 전 방화벽 기록을 남길 폴더(기본 ~/.local/state/ink-lightsail, 저장소 밖)
#   WAIT_TRIES, WAIT_INTERVAL  인스턴스 running 대기 횟수·간격 초(기본 40, 15)
#
# 자격증명: aws CLI 표준 변수를 그대로 쓴다. 에이전트처럼 HOME 이 다른 환경에서는
#   AWS_SHARED_CREDENTIALS_FILE=<사용자 홈>/.aws/credentials AWS_CONFIG_FILE=<사용자 홈>/.aws/config
#   AWS_PROFILE=ink-lightsail 을 함께 준다.

AWS_REGION="${AWS_REGION:-ap-northeast-2}"
AZ="${AZ:-${AWS_REGION}a}"
INSTANCE_NAME="${INSTANCE_NAME:-ink-app-1}"
STATIC_IP_NAME="${STATIC_IP_NAME:-ink-app-ip}"
KEY_PAIR_NAME="${KEY_PAIR_NAME:-ink-lightsail-key}"
SSH_PUBLIC_KEY="${SSH_PUBLIC_KEY:-$HOME/.ssh/ink-lightsail.pub}"
BUNDLE_ID="${BUNDLE_ID:-small_3_0}"
BUNDLE_RAM_GB="${BUNDLE_RAM_GB:-2.0}"
BLUEPRINT_ID="${BLUEPRINT_ID:-ubuntu_24_04}"
EXPECTED_PRICE="${EXPECTED_PRICE:-12.0}"
STATE_DIR="${STATE_DIR:-${XDG_STATE_HOME:-$HOME/.local/state}/ink-lightsail}"
WAIT_TRIES="${WAIT_TRIES:-40}"
WAIT_INTERVAL="${WAIT_INTERVAL:-15}"

APPLY=0

log()  { echo "[lightsail] $*"; }
warn() { echo "[lightsail] 주의: $*" >&2; }
die()  { echo "[lightsail] 중단: $1" >&2; exit "${2:-1}"; }

# 명령을 보여 주고, --apply 일 때만 실행한다(미리 보기에서는 출력만).
run() {
  local q
  if [ "$1" = awsr ]; then q="aws --region $AWS_REGION $(printf '%q ' "${@:2}")"; else q=$(printf '%q ' "$@"); fi
  if [ "$APPLY" = 1 ]; then
    echo "  \$ ${q% }"
    "$@"
  else
    echo "  (미리 보기) ${q% }"
  fi
}

# 읽기 전용 aws 호출. 리전을 항상 붙인다.
awsr() { aws --region "$AWS_REGION" "$@"; }

# 리소스 조회. 있으면 0 과 결과(stdout), 없으면(NotFoundException) 1, 그 밖의 오류는 중단.
# 사용: rc=0; out=$(lookup lightsail get-instance --instance-name X ...) || rc=$?
lookup() {
  local err out rc
  err=$(mktemp)
  rc=0; out=$(awsr "$@" 2>"$err") || rc=$?
  if [ "$rc" = 0 ]; then
    rm -f "$err"; printf '%s\n' "$out"; return 0
  fi
  if grep -q 'NotFoundException\|DoesNotExist' "$err"; then
    rm -f "$err"; return 1
  fi
  cat "$err" >&2; rm -f "$err"
  echo "[lightsail] 중단: 조회 실패: aws $*" >&2
  return 2
}

require_aws() {
  command -v aws >/dev/null 2>&1 || die "aws 명령이 없다. README 2-1절대로 CLI 를 설치한다(PATH 에 ~/.local/bin 포함 확인)."
}

show_identity() {
  local acct
  log "자격증명: AWS_PROFILE=${AWS_PROFILE:-(기본)} AWS_SHARED_CREDENTIALS_FILE=${AWS_SHARED_CREDENTIALS_FILE:-(기본 ~/.aws/credentials)} AWS_CONFIG_FILE=${AWS_CONFIG_FILE:-(기본 ~/.aws/config)}"
  acct=$(awsr sts get-caller-identity --query Account --output text) \
    || die "계정 확인 실패(자격증명 위치·프로필을 확인한다)"
  log "계정 ID: $acct, 리전: $AWS_REGION"
}

# 조회 결과 상태 변수(호출 뒤 채워짐)
KEY_EXISTS=0
INSTANCE_EXISTS=0; INSTANCE_STATE=""; INSTANCE_INFO=""
IP_EXISTS=0; IP_ADDRESS=""; IP_ATTACHED=""; IP_ATTACHED_TO=""

inspect_resources() {
  local out rc
  rc=0; out=$(lookup lightsail get-key-pair --key-pair-name "$KEY_PAIR_NAME" --query keyPair.name --output text) || rc=$?
  [ "$rc" = 2 ] && exit 1
  KEY_EXISTS=0; [ "$rc" = 0 ] && KEY_EXISTS=1

  rc=0; out=$(lookup lightsail get-instance --instance-name "$INSTANCE_NAME" \
    --query 'instance.[state.name,bundleId,blueprintId,location.availabilityZone]' --output text) || rc=$?
  [ "$rc" = 2 ] && exit 1
  INSTANCE_EXISTS=0; INSTANCE_STATE=""; INSTANCE_INFO=""
  if [ "$rc" = 0 ]; then
    INSTANCE_EXISTS=1; INSTANCE_INFO="$out"; INSTANCE_STATE=$(echo "$out" | awk '{print $1}')
  fi

  rc=0; out=$(lookup lightsail get-static-ip --static-ip-name "$STATIC_IP_NAME" \
    --query 'staticIp.[ipAddress,isAttached,attachedTo]' --output text) || rc=$?
  [ "$rc" = 2 ] && exit 1
  IP_EXISTS=0; IP_ADDRESS=""; IP_ATTACHED=""; IP_ATTACHED_TO=""
  if [ "$rc" = 0 ]; then
    IP_EXISTS=1
    read -r IP_ADDRESS IP_ATTACHED IP_ATTACHED_TO <<<"$out"
    [ "$IP_ATTACHED_TO" = "None" ] && IP_ATTACHED_TO=""
  fi

  log "현재 상태:"
  if [ "$KEY_EXISTS" = 1 ]; then echo "  키 페어   $KEY_PAIR_NAME: 있음"; else echo "  키 페어   $KEY_PAIR_NAME: 없음"; fi
  if [ "$INSTANCE_EXISTS" = 1 ]; then echo "  인스턴스  $INSTANCE_NAME: 있음 ($INSTANCE_INFO)"; else echo "  인스턴스  $INSTANCE_NAME: 없음"; fi
  if [ "$IP_EXISTS" = 1 ]; then
    echo "  고정 IP   $STATIC_IP_NAME: 있음 ($IP_ADDRESS, 붙음=$IP_ATTACHED${IP_ATTACHED_TO:+, 대상=$IP_ATTACHED_TO})"
  else
    echo "  고정 IP   $STATIC_IP_NAME: 없음"
  fi
}

# 사람이 대상 이름을 직접 입력해야 진행한다.
confirm_name() {
  local prompt="$1" expect="$2" ans
  printf '%s\n입력: ' "$prompt" >&2
  IFS= read -r ans || ans=""
  [ "$ans" = "$expect" ] || die "입력이 '$expect' 와 달라 아무것도 하지 않았다." 4
}
