#!/usr/bin/env bash
# check 의 조건은 작은따옴표로 넘겨 eval 할 때 펼친다.
# shellcheck disable=SC2016,SC2034
# lightsail-create.sh / lightsail-destroy.sh 를 가짜 aws(fake-aws)로 돌려 본다. 실제 AWS 를 부르지 않는다.
#   bash deployment/aws/tests/test-lightsail.sh
set -uo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
aws_dir="$(cd "$here/.." && pwd)"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/bin"
ln -s "$here/fake-aws" "$work/bin/aws"
ssh-keygen -q -t ed25519 -N '' -f "$work/id" >/dev/null 2>&1 || echo "ssh-ed25519 AAAAFAKE test" > "$work/id.pub"

PASS=0 FAILN=0
check() { if eval "$2"; then echo "  [OK]   $1"; PASS=$((PASS + 1)); else echo "  [FAIL] $1"; FAILN=$((FAILN + 1)); fi; }

# 새 가짜 상태를 만들고 스크립트를 돌린다. 결과: $out(출력), $rc(끝 코드), $S(상태 폴더)
fresh() { S="$work/state-$1"; rm -rf "$S"; mkdir -p "$S"; : > "$S/calls.log"; }
runs() {
  local script="$1"; shift
  out=$(cd "$work" && PATH="$work/bin:$PATH" FAKE_AWS_STATE="$S" SSH_PUBLIC_KEY="$work/id.pub" \
    STATE_DIR="$S/record" WAIT_INTERVAL=0 bash "$aws_dir/$script" "$@" 2>&1); rc=$?
}
mutating='import-key-pair|create-instances|allocate-static-ip|attach-static-ip|put-instance-public-ports|detach-static-ip|release-static-ip|delete-instance|delete-key-pair'

echo "== 1. 오프라인 미리 보기(aws 호출 없음)"
fresh offline
out=$(PATH="/usr/bin:/bin" bash "$aws_dir/lightsail-create.sh" --offline 2>&1); rc=$?
check "끝 코드 0" '[ $rc = 0 ]'
check "생성 명령 출력" 'grep -q "create-instances --instance-names ink-app-1" <<<"$out"'

echo "== 2. 미리 보기(빈 계정)"
fresh preview; runs lightsail-create.sh
check "끝 코드 0" '[ $rc = 0 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'
check "미리 보기로 생성 명령 출력" 'grep -q "(미리 보기) aws --region ap-northeast-2 lightsail create-instances" <<<"$out"'
check "가격 확인 출력" 'grep -q "가격 확인: \$12.0/월" <<<"$out"'
check "리소스가 생기지 않음" '[ ! -e "$S/key" ] && [ ! -e "$S/instance" ] && [ ! -e "$S/ip" ]'

echo "== 3. 가격이 다를 때 멈춤"
fresh price; FAKE_PRICE=14.0; export FAKE_PRICE; runs lightsail-create.sh --apply --yes; unset FAKE_PRICE
check "끝 코드 3" '[ $rc = 3 ]'
check "실제 가격 출력" 'grep -q "실제 가격 \$14.0/월" <<<"$out"'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'
fresh price2; FAKE_PRICE=14.0; export FAKE_PRICE; runs lightsail-create.sh --expected-price 14; unset FAKE_PRICE
check "--expected-price 14 이면 미리 보기 통과" '[ $rc = 0 ]'

echo "== 4. 확인 입력이 틀리면 만들지 않음"
fresh confirm
out=$(cd "$work" && echo "nope" | PATH="$work/bin:$PATH" FAKE_AWS_STATE="$S" SSH_PUBLIC_KEY="$work/id.pub" STATE_DIR="$S/record" WAIT_INTERVAL=0 bash "$aws_dir/lightsail-create.sh" --apply 2>&1); rc=$?
check "끝 코드 4" '[ $rc = 4 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'

echo "== 5. 정상 생성(--apply, 확인 입력)"
fresh apply
out=$(cd "$work" && echo "ink-app-1" | PATH="$work/bin:$PATH" FAKE_AWS_STATE="$S" SSH_PUBLIC_KEY="$work/id.pub" STATE_DIR="$S/record" WAIT_INTERVAL=0 bash "$aws_dir/lightsail-create.sh" --apply 2>&1); rc=$?
check "끝 코드 0" '[ $rc = 0 ]'
check "키·인스턴스·IP 생성" '[ -e "$S/key" ] && grep -q "^running small_3_0 ubuntu_24_04 ap-northeast-2a" "$S/instance" && grep -q "True ink-app-1" "$S/ip"'
check "user-data 는 sh 래퍼" 'grep -qx "#!/bin/sh" "$S/userdata-head"'
check "방화벽 22·80·443" '[ "$(cat "$S/ports" | tr "\n" ",")" = "22 22 tcp,80 80 tcp,443 443 tcp," ]'
check "바꾸기 전 포트 기록(22,80)" 'grep -q "\"fromPort\":80" "$S"/record/ports-before-*.json && ! grep -q 443 "$S"/record/ports-before-*.json'
check "고정 IP 출력" 'grep -q "고정 IP: 203.0.113.10" <<<"$out"'
check "호출 순서 key→instance→ip→attach→ports" '[ "$(grep -Eo "$mutating" "$S/calls.log" | tr "\n" " ")" = "import-key-pair create-instances allocate-static-ip attach-static-ip put-instance-public-ports " ]'

echo "== 6. 다시 실행(모두 있음): 덮어쓰지 않음"
: > "$S/calls.log"; runs lightsail-create.sh --apply --yes
check "끝 코드 0" '[ $rc = 0 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'
check "건너뜀 안내" '[ "$(grep -c "건너뜀" <<<"$out")" -ge 4 ]'

echo "== 7. 일부만 있음(인스턴스만): 나머지만 만든다"
fresh partial; echo "running small_3_0 ubuntu_24_04 ap-northeast-2a" > "$S/instance"; printf '22 22 tcp\n' > "$S/ports"
runs lightsail-create.sh --apply --yes
check "끝 코드 0" '[ $rc = 0 ]'
check "create-instances·import-key-pair 호출 없음" '! grep -Eq "create-instances|import-key-pair" "$S/calls.log"'
check "IP 확보·붙이기·방화벽 실행" 'grep -q allocate-static-ip "$S/calls.log" && grep -q attach-static-ip "$S/calls.log" && grep -q put-instance-public-ports "$S/calls.log"'

echo "== 8. 설정이 다른 인스턴스가 이미 있음: 멈춤"
fresh diff; echo "running medium_3_0 ubuntu_24_04 ap-northeast-2a" > "$S/instance"; printf '22 22 tcp\n' > "$S/ports"
runs lightsail-create.sh --apply --yes
check "끝 코드 5" '[ $rc = 5 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'

echo "== 9. 고정 IP 가 다른 인스턴스에 붙어 있음: 멈춤"
fresh otherip; echo "198.51.100.7 True other-1" > "$S/ip"
runs lightsail-create.sh --apply --yes
check "끝 코드 5" '[ $rc = 5 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'

echo "== 10. 조회 권한 오류는 '없음'으로 취급하지 않고 멈춤"
fresh deny; FAKE_DENY=get-instance; export FAKE_DENY; runs lightsail-create.sh --apply --yes; unset FAKE_DENY
check "끝 코드 0 아님" '[ $rc != 0 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'

echo "== 11. 되돌리기 미리 보기"
S="$work/state-apply"; : > "$S/calls.log"; runs lightsail-destroy.sh
check "끝 코드 0" '[ $rc = 0 ]'
check "대상 이름 표시" 'grep -q "고정 IP ink-app-ip (203.0.113.10)" <<<"$out" && grep -q "인스턴스 ink-app-1 삭제" <<<"$out" && grep -q "키 페어 ink-lightsail-key 삭제" <<<"$out"'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'

echo "== 12. 되돌리기 확인 입력이 틀리면 지우지 않음"
out=$(cd "$work" && echo "ink" | PATH="$work/bin:$PATH" FAKE_AWS_STATE="$S" bash "$aws_dir/lightsail-destroy.sh" --apply 2>&1); rc=$?
check "끝 코드 4" '[ $rc = 4 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'

echo "== 13. 되돌리기 --keep-key"
out=$(cd "$work" && echo "ink-app-1" | PATH="$work/bin:$PATH" FAKE_AWS_STATE="$S" bash "$aws_dir/lightsail-destroy.sh" --apply --keep-key 2>&1); rc=$?
check "끝 코드 0" '[ $rc = 0 ]'
check "순서 detach→release→delete-instance" '[ "$(grep -Eo "$mutating" "$S/calls.log" | tr "\n" " ")" = "detach-static-ip release-static-ip delete-instance " ]'
check "IP·인스턴스 없음, 키 남음" '[ ! -e "$S/ip" ] && [ ! -e "$S/instance" ] && [ -e "$S/key" ]'

echo "== 14. 되돌리기 다시 실행(키만 남음)"
: > "$S/calls.log"
out=$(cd "$work" && echo "ink-app-1" | PATH="$work/bin:$PATH" FAKE_AWS_STATE="$S" bash "$aws_dir/lightsail-destroy.sh" --apply 2>&1); rc=$?
check "끝 코드 0" '[ $rc = 0 ]'
check "delete-key-pair 만 호출" '[ "$(grep -Eo "$mutating" "$S/calls.log" | tr "\n" " ")" = "delete-key-pair " ]'
: > "$S/calls.log"; runs lightsail-destroy.sh --apply
check "모두 없으면 확인 없이 '지울 대상 없음'으로 끝" '[ $rc = 0 ] && grep -q "지울 대상이 없다" <<<"$out"'

echo "== 15. 다른 인스턴스에 붙은 IP 는 되돌리기에서도 건드리지 않음"
fresh otherip2; echo "198.51.100.7 True other-1" > "$S/ip"
out=$(cd "$work" && echo "ink-app-1" | PATH="$work/bin:$PATH" FAKE_AWS_STATE="$S" bash "$aws_dir/lightsail-destroy.sh" --apply 2>&1); rc=$?
check "끝 코드 5" '[ $rc = 5 ]'
check "바꾸는 호출 없음" '! grep -Eq "$mutating" "$S/calls.log"'

echo
echo "결과: 통과 $PASS, 실패 $FAILN"
[ "$FAILN" = 0 ]
