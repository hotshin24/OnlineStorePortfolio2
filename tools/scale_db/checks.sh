#!/bin/bash
# 대용량 DB 백엔드(8095)에 관리자로 로그인해 매일 검증 작업을 수동 실행한다
B=http://localhost:8095
J=/private/tmp/claude-501/s/526949792294/scratchpad/scale/cj.txt
rm -f "$J"
curl -s -c "$J" -b "$J" -H 'Content-Type: application/json' -H 'X-Sales-Channel: PC' \
  -d '{"loginId":"admin.root","password":"Admin1234!"}' $B/api/admin/auth/login > /dev/null
csrf() { awk '$6=="SHOP_ADMIN_CSRF"{print $7}' "$J"; }
CODE=$(curl -s -c "$J" -b "$J" $B/api/admin/auth/mfa/demo-code | python3 -c 'import sys,json; print(json.load(sys.stdin)["code"])')
curl -s -c "$J" -b "$J" -H 'Content-Type: application/json' -H "X-CSRF-Token: $(csrf)" -d "{\"code\":\"$CODE\"}" $B/api/admin/auth/mfa > /dev/null
for job in "$@"; do
  curl -s -c "$J" -b "$J" -H 'Content-Type: application/json' -H "X-CSRF-Token: $(csrf)" -d '{}' $B/api/admin/batch-jobs/$job/runs
  echo
done
