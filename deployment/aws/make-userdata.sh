#!/usr/bin/env bash
# bootstrap.sh 를 Lightsail user-data(launch script)로 넘길 수 있게 감싼다.
#
# Lightsail 은 사용자 launch script 를 자체 초기화 스크립트와 합쳐 실행하므로 첫 줄의
# `#!/usr/bin/env bash` 가 무시되고 sh 로 돌 수 있다. 그래서 sh 에서도 안전한 래퍼를 만든다:
#   1. heredoc 으로 bootstrap.sh 원문을 /root/ink-bootstrap.sh 에 그대로 쓴다.
#   2. bash 로 실행하고 결과를 /var/log/ink-bootstrap.log 에 남긴다.
#
# 사용: bash deployment/aws/make-userdata.sh > /tmp/ink-userdata.sh
#       aws lightsail create-instances ... --user-data file:///tmp/ink-userdata.sh
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
src="$here/bootstrap.sh"
marker="INK_BOOTSTRAP_EOF"

if grep -qx "$marker" "$src"; then
  echo "bootstrap.sh 안에 종료 표식($marker)과 같은 줄이 있다" >&2
  exit 1
fi

cat <<HEAD
#!/bin/sh
# ink 앱 서버 초기 구성(user-data). 원본: deployment/aws/bootstrap.sh
cat > /root/ink-bootstrap.sh <<'$marker'
HEAD
cat "$src"
cat <<TAIL
$marker
chmod 700 /root/ink-bootstrap.sh
bash /root/ink-bootstrap.sh > /var/log/ink-bootstrap.log 2>&1
TAIL
