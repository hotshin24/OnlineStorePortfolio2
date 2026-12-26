#!/bin/bash
# 포트 연결이나 임의 404/500 응답이 아니라 DB를 조회하는 공개 API의 200을 확인한다.
wait_backend() {
  local url="$1" log="$2" code=000 attempt
  for ((attempt=0; attempt<180; attempt++)); do
    code=$(curl --silent --output /dev/null --write-out '%{http_code}' \
      --connect-timeout 2 --max-time 2 --header 'X-Sales-Channel: PC' "$url") || code=000
    if [ "$code" = 200 ]; then return 0; fi
    sleep 2
  done
  echo "백엔드 준비 실패: $url (HTTP $code), 로그: $log" >&2
  return 1
}
