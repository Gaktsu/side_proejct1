#!/usr/bin/env bash
# 시연용 외부 공개: 노트북의 화면(localhost:3000)을 Cloudflare 임시 터널로 HTTPS 주소에 연결한다.
# 계정 불필요, 실행할 때마다 https://<무작위>.trycloudflare.com 주소가 새로 나온다. Ctrl+C로 종료하면 바로 닫힌다.
# 먼저 `sudo docker compose up -d`로 전체를 켜 둔다. 비밀번호는 .env의 APP_USERS_PASSWORD
set -euo pipefail
CLOUDFLARED="${CLOUDFLARED:-$HOME/.local/bin/cloudflared}"
LOG="${TMPDIR:-/tmp}/demo-tunnel.log"
ENV_FILE="$(dirname "$0")/../.env"
# .env에서 비밀번호 한 줄만 읽는다 (API 키 등 다른 값은 화면에 내보내지 않는다)
PASSWORD="$(grep -E '^APP_USERS_PASSWORD=' "$ENV_FILE" 2>/dev/null | tail -1 | cut -d= -f2-)"
PASSWORD="${PASSWORD:-1234}"

if ! curl -sf -o /dev/null http://localhost:3000/; then
  echo "localhost:3000(화면)이 응답하지 않습니다. 먼저 'sudo docker compose up -d'를 실행하세요." >&2
  exit 1
fi
echo "터널을 여는 중… (cloudflared 로그: $LOG, 종료는 Ctrl+C)"
# cloudflared 로그는 파일로 보내고, 접속 주소만 골라 크게 보여 준다
"$CLOUDFLARED" tunnel --no-autoupdate --url http://localhost:3000 2>&1 | while IFS= read -r line; do
  echo "$line" >> "$LOG"
  if [[ $line =~ (https://[a-z0-9-]+\.trycloudflare\.com) ]]; then
    echo
    echo "  ==================================================="
    echo "   접속 주소: ${BASH_REMATCH[1]}"
    echo "   로그인   : member1 / member2 (팀원), approver1 (최종 담당자)"
    echo "   비밀번호 : ${PASSWORD}"
    echo "  ==================================================="
    echo "   (연결까지 10초쯤 걸릴 수 있습니다. 끄려면 Ctrl+C)"
  fi
  # 짧은 시간에 여러 번 열면 Cloudflare가 임시 터널 생성을 잠시 막는다
  if [[ $line == *"status 429"* ]]; then
    echo "Cloudflare가 터널 생성을 잠시 막았습니다(요청 과다). 몇 분 뒤 다시 실행하세요." >&2
  fi
done
