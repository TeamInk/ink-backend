#!/usr/bin/env bash
# ink 앱 서버용 Lightsail 리소스를 만든다(README 2-2절을 스크립트로 옮긴 것).
#
#   bash lightsail-create.sh               # 미리 보기(기본): 조회만 하고 실행할 명령을 출력한다. 아무것도 만들지 않는다
#   bash lightsail-create.sh --offline     # aws 호출 없이 명령 순서만 출력한다(CLI·자격증명이 없을 때)
#   bash lightsail-create.sh --apply       # 실제 생성. 인스턴스 이름을 입력해 확인한 뒤 진행한다(과금 시작)
#   bash lightsail-create.sh --apply --yes # 확인 입력 없이 생성(승인을 받은 뒤 에이전트가 실행할 때)
#   옵션: --expected-price <USD>  월 기대 가격(기본 12.0, 환경 변수 EXPECTED_PRICE 와 같다)
#
# 순서: 0) 조회(계정, 가용 영역, 요금제 ID·가격, Ubuntu 이미지, 기존 리소스)
#       1) 키 페어 가져오기 2) user-data 만들기 3) 인스턴스 생성 4) running 대기
#       5) 고정 IP 확보 6) 붙이기 7) IP 확인 8) 기존 방화벽 기록 9) 22·80·443 만 열기
#
# 다시 실행해도 안전하다: 이미 있는 리소스는 덮어쓰지 않고 건너뛰며, 다른 인스턴스에 붙은 고정 IP 처럼
# 예상과 다른 상태면 멈춘다. 되돌리기는 lightsail-destroy.sh.
#
# 끝 코드: 0 정상, 1 오류, 2 사용법, 3 가격·요금제·이미지 불일치(아무것도 만들지 않음), 4 확인 입력 거절,
#          5 기존 리소스가 예상과 다름
# 설정 변수는 lightsail-lib.sh 머리말 참고.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=deployment/aws/lightsail-lib.sh
. "$here/lightsail-lib.sh"

OFFLINE=0
YES=0
while [ $# -gt 0 ]; do
  case "$1" in
    --apply) APPLY=1 ;;
    --offline) OFFLINE=1 ;;
    --yes) YES=1 ;;
    --expected-price) [ $# -ge 2 ] || die "--expected-price 에 값이 필요하다" 2; EXPECTED_PRICE="$2"; shift ;;
    --expected-price=*) EXPECTED_PRICE="${1#*=}" ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) die "알 수 없는 옵션: $1 (--help 참고)" 2 ;;
  esac
  shift
done
[ "$APPLY" = 1 ] && [ "$OFFLINE" = 1 ] && die "--apply 와 --offline 은 함께 쓸 수 없다" 2

PORTS=(22 80 443)
# shellcheck disable=SC2054  # 쉼표는 aws --port-infos 의 shorthand 문법이다
PORT_INFOS=(fromPort=22,toPort=22,protocol=tcp fromPort=80,toPort=80,protocol=tcp fromPort=443,toPort=443,protocol=tcp)

log "설정: 리전 $AWS_REGION, 가용 영역 $AZ, 인스턴스 $INSTANCE_NAME, 고정 IP $STATIC_IP_NAME, 키 $KEY_PAIR_NAME"
log "      요금제 $BUNDLE_ID(메모리 ${BUNDLE_RAM_GB}GB, 기대 가격 \$$EXPECTED_PRICE/월), 이미지 $BLUEPRINT_ID, 공개키 $SSH_PUBLIC_KEY"
if [ "$APPLY" = 1 ]; then log "모드: 실제 생성(--apply)"; else log "모드: 미리 보기(아무것도 만들지 않음)"; fi

# ---------------------------------------------------------------- 오프라인: 명령 순서만
if [ "$OFFLINE" = 1 ]; then
  cat <<EOF
[lightsail] 오프라인 미리 보기: aws 를 부르지 않는다. 실제 실행 때는 아래 0번 조회 결과로 건너뛸 단계가 정해진다.
  0 aws sts get-caller-identity --query Account --output text
  0 aws --region $AWS_REGION lightsail get-regions --include-availability-zones ...   (가용 영역 $AZ 확인)
  0 aws --region $AWS_REGION lightsail get-bundles ...                                ($BUNDLE_ID 가격 = \$$EXPECTED_PRICE 확인, 다르면 멈춤)
  0 aws --region $AWS_REGION lightsail get-blueprints ...                             ($BLUEPRINT_ID 확인)
  0 aws --region $AWS_REGION lightsail get-key-pair / get-instance / get-static-ip    (이미 있는지)
  1 aws --region $AWS_REGION lightsail import-key-pair --key-pair-name $KEY_PAIR_NAME --public-key-base64 <$SSH_PUBLIC_KEY 내용>
  2 bash $here/make-userdata.sh > <임시 파일>
  3 aws --region $AWS_REGION lightsail create-instances --instance-names $INSTANCE_NAME --availability-zone $AZ --blueprint-id $BLUEPRINT_ID --bundle-id $BUNDLE_ID --key-pair-name $KEY_PAIR_NAME --ip-address-type ipv4 --user-data file://<임시 파일> --tags key=project,value=ink   (과금 시작)
  4 aws --region $AWS_REGION lightsail get-instance-state --instance-name $INSTANCE_NAME   (running 까지 반복)
  5 aws --region $AWS_REGION lightsail allocate-static-ip --static-ip-name $STATIC_IP_NAME
  6 aws --region $AWS_REGION lightsail attach-static-ip --static-ip-name $STATIC_IP_NAME --instance-name $INSTANCE_NAME
  7 aws --region $AWS_REGION lightsail get-static-ip --static-ip-name $STATIC_IP_NAME --query staticIp.ipAddress --output text
  8 aws --region $AWS_REGION lightsail get-instance-port-states --instance-name $INSTANCE_NAME --output json > $STATE_DIR/ports-before-<시각>.json
  9 aws --region $AWS_REGION lightsail put-instance-public-ports --instance-name $INSTANCE_NAME --port-infos ${PORT_INFOS[*]}
EOF
  exit 0
fi

require_aws

# ---------------------------------------------------------------- 0. 조회(읽기 전용)
show_identity

zones=$(awsr lightsail get-regions --include-availability-zones \
  --query "regions[?name=='$AWS_REGION'].availabilityZones[].zoneName" --output text)
case " $(echo "$zones" | tr '\t\n' '  ') " in
  *" $AZ "*) log "가용 영역 $AZ 확인 (리전의 영역: $(echo "$zones" | tr '\t\n' '  '))" ;;
  *) die "가용 영역 $AZ 가 $AWS_REGION 에 없다 (있는 영역: ${zones:-없음})" 3 ;;
esac

bundle=$(awsr lightsail get-bundles \
  --query "bundles[?bundleId=='$BUNDLE_ID'].[bundleId,price,ramSizeInGb,cpuCount,diskSizeInGb,transferPerMonthInGb,isActive]" \
  --output text)
if [ -z "$bundle" ]; then
  warn "요금제 $BUNDLE_ID 가 없다. ${BUNDLE_RAM_GB}GB Linux 후보:"
  awsr lightsail get-bundles \
    --query "bundles[?ramSizeInGb==\`$BUNDLE_RAM_GB\` && contains(supportedPlatforms,'LINUX_UNIX') && isActive].[bundleId,price,publicIpv4AddressCount]" \
    --output text >&2 || true
  die "BUNDLE_ID 를 확인한다. 아무것도 만들지 않았다." 3
fi
read -r b_id b_price b_ram b_cpu b_disk b_transfer b_active <<<"$bundle"
log "요금제 $b_id: 월 \$$b_price, 메모리 ${b_ram}GB, vCPU $b_cpu, 디스크 ${b_disk}GB, 전송 ${b_transfer}GB, 활성 $b_active"
[ "$b_active" = "True" ] || die "요금제 $b_id 가 활성이 아니다. 아무것도 만들지 않았다." 3
awk -v a="$b_ram" -v b="$BUNDLE_RAM_GB" 'BEGIN { exit !(a+0 == b+0) }' \
  || die "요금제 $b_id 메모리 ${b_ram}GB 가 기대값 ${BUNDLE_RAM_GB}GB 와 다르다. 아무것도 만들지 않았다." 3
if ! awk -v a="$b_price" -v b="$EXPECTED_PRICE" 'BEGIN { exit !(a+0 == b+0) }'; then
  echo "[lightsail] 가격 불일치: 조회한 실제 가격 \$$b_price/월, 기대 가격 \$$EXPECTED_PRICE/월 (요금제 $b_id, 리전 $AWS_REGION)" >&2
  die "가격이 달라 아무것도 만들지 않았다. 새 가격으로 승인을 받은 뒤 --expected-price $b_price 로 다시 실행한다." 3
fi
log "가격 확인: \$$b_price/월 = 기대 가격 (부가세 별도)"

bp=$(awsr lightsail get-blueprints --query "blueprints[?blueprintId=='$BLUEPRINT_ID'].[blueprintId,version,isActive]" --output text)
if [ -z "$bp" ] || [ "$(echo "$bp" | awk -F'\t' '{print $3}')" != "True" ]; then
  warn "이미지 $BLUEPRINT_ID 를 쓸 수 없다. Ubuntu 후보:"
  awsr lightsail get-blueprints --query "blueprints[?starts_with(blueprintId,'ubuntu') && isActive].[blueprintId,version]" --output text >&2 || true
  die "BLUEPRINT_ID 를 확인한다. 아무것도 만들지 않았다." 3
fi
log "이미지 확인: $(echo "$bp" | awk -F'\t' '{print $1, $2}')"

inspect_resources

# 예상과 다른 기존 상태는 손대지 않고 멈춘다.
if [ "$IP_EXISTS" = 1 ] && [ "$IP_ATTACHED" = "True" ] && [ "$IP_ATTACHED_TO" != "$INSTANCE_NAME" ]; then
  die "고정 IP $STATIC_IP_NAME 가 다른 인스턴스($IP_ATTACHED_TO)에 붙어 있다. 건드리지 않고 멈춘다." 5
fi
if [ "$INSTANCE_EXISTS" = 1 ]; then
  read -r _st i_bundle i_bp i_az <<<"$INSTANCE_INFO"
  if [ "$i_bundle" != "$BUNDLE_ID" ] || [ "$i_bp" != "$BLUEPRINT_ID" ] || [ "$i_az" != "$AZ" ]; then
    die "인스턴스 $INSTANCE_NAME 가 이미 있으나 설정이 다르다(요금제 $i_bundle, 이미지 $i_bp, 영역 $i_az). 덮어쓰지 않고 멈춘다." 5
  fi
fi
if [ "$KEY_EXISTS" = 0 ] && [ "$INSTANCE_EXISTS" = 0 ] && [ ! -f "$SSH_PUBLIC_KEY" ]; then
  die "SSH 공개키 $SSH_PUBLIC_KEY 가 없다(SSH_PUBLIC_KEY 로 경로 지정, README 2-1절 4번)." 1
fi

if [ "$APPLY" = 1 ] && [ "$YES" = 0 ]; then
  confirm_name "위 설정으로 Lightsail 리소스를 만든다(월 \$$b_price 과금 시작). 계속하려면 인스턴스 이름($INSTANCE_NAME)을 입력한다." "$INSTANCE_NAME"
fi

# ---------------------------------------------------------------- 1. 키 페어
log "1. 키 페어"
if [ "$KEY_EXISTS" = 1 ]; then
  log "   이미 있음, 건너뜀(덮어쓰지 않는다. 다른 키로 바꾸려면 lightsail-destroy.sh 로 지운 뒤 다시)"
elif [ "$INSTANCE_EXISTS" = 1 ]; then
  log "   인스턴스가 이미 있어 키를 새로 가져오지 않는다(인스턴스에 들어간 키는 바뀌지 않는다)"
else
  run awsr lightsail import-key-pair --key-pair-name "$KEY_PAIR_NAME" --public-key-base64 "$(cat "$SSH_PUBLIC_KEY")"
fi

# ---------------------------------------------------------------- 2~4. 인스턴스
log "2~4. 인스턴스"
if [ "$INSTANCE_EXISTS" = 1 ]; then
  log "   이미 있음($INSTANCE_STATE), 생성 건너뜀(user-data 는 처음 만들 때만 돈다. 필요하면 SSH 로 bootstrap.sh 실행)"
else
  userdata=$(mktemp "${TMPDIR:-/tmp}/ink-userdata.XXXXXX")
  trap 'rm -f "$userdata"' EXIT
  bash "$here/make-userdata.sh" > "$userdata"
  log "   user-data 생성: $userdata ($(wc -c < "$userdata") 바이트)"
  run awsr lightsail create-instances --instance-names "$INSTANCE_NAME" --availability-zone "$AZ" \
    --blueprint-id "$BLUEPRINT_ID" --bundle-id "$BUNDLE_ID" --key-pair-name "$KEY_PAIR_NAME" \
    --ip-address-type ipv4 --user-data "file://$userdata" --tags key=project,value=ink
fi
if [ "$APPLY" = 1 ] && [ "$INSTANCE_STATE" != "running" ]; then
  state=""
  for ((i = 1; i <= WAIT_TRIES; i++)); do
    state=$(awsr lightsail get-instance-state --instance-name "$INSTANCE_NAME" --query state.name --output text || true)
    log "   상태: ${state:-조회 실패} ($i/$WAIT_TRIES)"
    [ "$state" = "running" ] && break
    sleep "$WAIT_INTERVAL"
  done
  [ "$state" = "running" ] || die "인스턴스가 running 이 되지 않았다. 콘솔에서 확인 후 다시 실행한다(다시 실행해도 안전)." 1
elif [ "$APPLY" = 0 ]; then
  echo "  (미리 보기) aws --region $AWS_REGION lightsail get-instance-state --instance-name $INSTANCE_NAME   # running 까지 반복"
fi

# ---------------------------------------------------------------- 5~7. 고정 IP
log "5~7. 고정 IP"
if [ "$IP_EXISTS" = 1 ]; then
  log "   이미 있음($IP_ADDRESS), 확보 건너뜀"
else
  run awsr lightsail allocate-static-ip --static-ip-name "$STATIC_IP_NAME"
fi
if [ "$IP_EXISTS" = 1 ] && [ "$IP_ATTACHED_TO" = "$INSTANCE_NAME" ]; then
  log "   이미 $INSTANCE_NAME 에 붙어 있음, 건너뜀"
else
  run awsr lightsail attach-static-ip --static-ip-name "$STATIC_IP_NAME" --instance-name "$INSTANCE_NAME"
fi
if [ "$APPLY" = 1 ]; then
  ip=$(awsr lightsail get-static-ip --static-ip-name "$STATIC_IP_NAME" --query staticIp.ipAddress --output text)
  log "   고정 IP: $ip  (DNS·GitHub SSH_HOST_APP 에 쓸 값)"
fi

# ---------------------------------------------------------------- 8~9. 방화벽
log "8~9. 방화벽(22·80·443 만)"
if [ "$INSTANCE_EXISTS" = 1 ] || [ "$APPLY" = 1 ]; then
  mkdir -p "$STATE_DIR"
  before="$STATE_DIR/ports-before-$INSTANCE_NAME-$(date +%Y%m%d-%H%M%S).json"
  awsr lightsail get-instance-port-states --instance-name "$INSTANCE_NAME" --output json > "$before"
  log "   기존 포트 상태를 $before 에 기록했다(되돌릴 때 이 값으로 put-instance-public-ports)"
  current=$(awsr lightsail get-instance-port-states --instance-name "$INSTANCE_NAME" \
    --query "portStates[?state=='open'].[fromPort,toPort,protocol]" --output text | awk '{print $1"-"$2"/"$3}' | sort -u | tr '\n' ' ')
  want=$(for p in "${PORTS[@]}"; do echo "$p-$p/tcp"; done | sort -u | tr '\n' ' ')
  log "   지금 열린 포트: ${current:-없음}"
  if [ "$current" = "$want" ]; then
    log "   이미 원하는 상태, 건너뜀"
  else
    run awsr lightsail put-instance-public-ports --instance-name "$INSTANCE_NAME" --port-infos "${PORT_INFOS[@]}"
  fi
else
  echo "  (미리 보기) aws --region $AWS_REGION lightsail get-instance-port-states --instance-name $INSTANCE_NAME --output json > $STATE_DIR/ports-before-...json"
  run awsr lightsail put-instance-public-ports --instance-name "$INSTANCE_NAME" --port-infos "${PORT_INFOS[@]}"
fi

echo
if [ "$APPLY" = 1 ]; then
  log "완료. 다음: README 2-2절 10번(SSH 로 bootstrap 확인), 3절(서버 준비)."
else
  log "미리 보기 끝. 아무것도 만들지 않았다. 승인 후 --apply 로 실행한다."
fi
