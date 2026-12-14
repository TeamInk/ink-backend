#!/usr/bin/env bash
# lightsail-create.sh 로 만든 리소스를 되돌린다(지운다). README 2-2절 "전부 되돌리는 순서" 6 → 5 → 3 → 1.
#
#   bash lightsail-destroy.sh                  # 미리 보기(기본): 지울 대상과 명령만 출력한다
#   bash lightsail-destroy.sh --apply          # 대상 이름을 보여 주고, 인스턴스 이름을 입력받은 뒤 지운다
#   옵션: --keep-ip        고정 IP 는 그대로 둔다(분리·반납 안 함. 붙지 않은 채 1시간 넘으면 시간당 $0.005)
#         --keep-instance  인스턴스는 그대로 둔다
#         --keep-key       키 페어는 그대로 둔다
#
# 지우는 순서: 고정 IP 분리 → 고정 IP 반납(IP 를 잃는다) → 인스턴스 삭제(디스크 포함, 되살릴 수 없음) → 키 페어 삭제.
# 없는 리소스는 건너뛴다. 고정 IP 가 다른 인스턴스에 붙어 있으면 건드리지 않고 멈춘다.
# 확인 입력은 일부러 건너뛸 방법을 두지 않았다(지우기는 사람이 확인한다).
#
# 끝 코드: 0 정상, 1 오류, 2 사용법, 4 확인 입력 거절, 5 기존 리소스가 예상과 다름
# IAM 사용자에게 Rollback 권한(DetachStaticIp, ReleaseStaticIp, DeleteInstance, DeleteKeyPair)이 없으면
# --apply 는 권한 오류로 멈춘다. 그때는 사람이 콘솔에서 지운다(README 2-1절).
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=deployment/aws/lightsail-lib.sh
. "$here/lightsail-lib.sh"

KEEP_IP=0 KEEP_INSTANCE=0 KEEP_KEY=0
while [ $# -gt 0 ]; do
  case "$1" in
    --apply) APPLY=1 ;;
    --keep-ip) KEEP_IP=1 ;;
    --keep-instance) KEEP_INSTANCE=1 ;;
    --keep-key) KEEP_KEY=1 ;;
    -h|--help) sed -n '2,18p' "$0"; exit 0 ;;
    *) die "알 수 없는 옵션: $1 (--help 참고)" 2 ;;
  esac
  shift
done

if [ "$APPLY" = 1 ]; then log "모드: 실제 삭제(--apply)"; else log "모드: 미리 보기(아무것도 지우지 않음)"; fi
require_aws
show_identity
inspect_resources

if [ "$IP_EXISTS" = 1 ] && [ "$KEEP_IP" = 0 ] && [ "$IP_ATTACHED" = "True" ] && [ "$IP_ATTACHED_TO" != "$INSTANCE_NAME" ]; then
  die "고정 IP $STATIC_IP_NAME 가 다른 인스턴스($IP_ATTACHED_TO)에 붙어 있다. 건드리지 않고 멈춘다." 5
fi

targets=()
[ "$IP_EXISTS" = 1 ] && [ "$KEEP_IP" = 0 ] && targets+=("고정 IP $STATIC_IP_NAME ($IP_ADDRESS) 분리·반납: 이 IP 는 다시 받을 수 없다. DNS 가 이 IP 를 가리키면 먼저 되돌린다")
[ "$INSTANCE_EXISTS" = 1 ] && [ "$KEEP_INSTANCE" = 0 ] && targets+=("인스턴스 $INSTANCE_NAME 삭제: 디스크까지 지워지고 되살릴 수 없다")
[ "$KEY_EXISTS" = 1 ] && [ "$KEEP_KEY" = 0 ] && targets+=("키 페어 $KEY_PAIR_NAME 삭제: 로컬 SSH 키 파일은 지우지 않는다")

if [ "${#targets[@]}" = 0 ]; then
  log "지울 대상이 없다(이미 없거나 --keep-* 로 제외)."
  exit 0
fi

log "지울 대상(리전 $AWS_REGION):"
for t in "${targets[@]}"; do echo "  - $t"; done

if [ "$APPLY" = 1 ]; then
  confirm_name "정말 지우려면 인스턴스 이름($INSTANCE_NAME)을 입력한다." "$INSTANCE_NAME"
fi

if [ "$IP_EXISTS" = 1 ] && [ "$KEEP_IP" = 0 ]; then
  if [ "$IP_ATTACHED" = "True" ]; then
    run awsr lightsail detach-static-ip --static-ip-name "$STATIC_IP_NAME"
  fi
  run awsr lightsail release-static-ip --static-ip-name "$STATIC_IP_NAME"
fi
if [ "$INSTANCE_EXISTS" = 1 ] && [ "$KEEP_INSTANCE" = 0 ]; then
  run awsr lightsail delete-instance --instance-name "$INSTANCE_NAME"
fi
if [ "$KEY_EXISTS" = 1 ] && [ "$KEEP_KEY" = 0 ]; then
  run awsr lightsail delete-key-pair --key-pair-name "$KEY_PAIR_NAME"
fi

echo
if [ "$APPLY" = 1 ]; then
  log "삭제 요청 완료. 남은 과금은 지운 시점까지의 시간 요금뿐이다. 콘솔이나 이 스크립트 미리 보기로 남은 것이 없는지 확인한다."
else
  log "미리 보기 끝. 아무것도 지우지 않았다."
fi
