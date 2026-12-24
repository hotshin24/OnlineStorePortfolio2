#!/bin/bash
# 차례를 잡은 뒤 한 커밋의 확인을 처음부터 끝까지 돌리고 정리한다. 모델은 가짜이고 유료 호출이 없다.
# 사용: round.sh <커밋> [front]   front를 주면 고객 화면까지(대본 시험, 숨긴 상품). 결과: <VC_DATA>/night/<커밋>/summary.md
# 끊기면 같은 명령을 다시 한다. 끝날 때 이 시험이 띄운 것만 내린다. 차례표는 건드리지 않는다
set -uo pipefail; H="$(cd "$(dirname "$0")" && pwd)"; . "$H/env.sh"; C="$(git -C "$H" rev-parse --short=8 "$1")"; F="${2:-}"; N="$VC/night/$C"; mkdir -p "$N"; S="$N/summary.md"; cd "$H"
[ -d "/Volumes/Extreme SSD/fastcampus" ] || { echo "외장 SSD가 없음"; exit 1; }
[ "$(df -g "$HOME" | awk 'END{print $4}')" -ge 15 ] || { echo "디스크 여유가 15GB보다 적음"; exit 1; }
say() { echo "| $1 | $2 | $3 |" | tee -a "$S"; }
step() { local n="$1" t0=$SECONDS; shift; "$@" > "$N/$n.log" 2>&1; local r=$?; say "$n" "$([ $r = 0 ] && echo 통과 || echo "틀림($r)")" "$(tail -1 "$N/$n.log" | tr '|' '/' | cut -c1-160), $((SECONDS - t0))초"; return $r; }
finish() { bash db.sh down >> "$N/down.log" 2>&1; docker ps -a --format '{{.Names}}' | grep -qx shop-vc && say 정리 "안 됨" "shop-vc가 남음" || say 정리 완료 "$(date '+%m-%d %H:%M')"; }
printf '# %s 확인 (%s, 격리 DB shop-vc, 가짜 모델)\n\n| 확인 | 결과 | 끝줄, 시간 |\n|---|---|---|\n' "$C" "$(date '+%Y-%m-%d %H:%M')" > "$S"
# 지난 커밋의 결과(out)는 이름을 바꿔 남기고, 소스 복사본은 커밋에서 언제든 다시 꺼낼 수 있어 지운다 (하나에 0.5GB, 12-24에 열 개가 쌓임)
O="$(cat "$VC/src/COMMIT" 2>/dev/null || echo 없음)"; T="$(date +%H%M%S)"
case "$C" in "${O:0:8}") ;; *) [ -d "$VC/src" ] && rm -rf "${VC:?}/src"; [ -d "$VC/out" ] && mv "$VC/out" "$VC/out_${O:0:8}_$T"; mkdir -p "$VC/out";; esac
trap finish EXIT
step up bash db.sh up "$C" || exit 1; cp "$VC"/src/frontend/e2e/.logs/demo*.log "$N/" 2>/dev/null || true; step envcheck bash db.sh envcheck || exit 1
step stats_prep node stats_prep.mjs; sleep 15; bash db.sh save > "$N/save.log" 2>&1
if [ "$F" != short ]; then step batch_fail python3 batch_fail.py put; step toolcheck bash toolcheck.sh; step opscheck_fail python3 opscheck.py run "$N/ops_fail.json"; step batch_fail_drop python3 batch_fail.py drop; cp "$VC/out/tools/result.md" "$N/" 2>/dev/null; step findcheck bash findcheck.sh; step moretools bash moretools.sh; step finder_run bash finder_run.sh; step finder_truth python3 finder.py truth; step finder_hidden python3 finder.py truth --hidden; step blind python3 blind.py check; step aiflow node aiflow.mjs; sleep 61; fi
[ "$F" = short ] && sleep 61   # 관리자 로그인 번호는 60초에 한 번
step crosscheck node crosscheck.mjs
if [ "$F" = front ] || [ "$F" = short ]; then step front bash db.sh front && { step hidden node hidden_check.mjs MW26FWKN106 MW26FWKN118; n=; for i in $(seq -w 1 99); do ls -d "$VC/runs/r$i-"* >/dev/null 2>&1 || { n=$i; break; }; done; [ -n "$n" ] || say 대본 틀림 "빈 회차 번호가 없음"; for x in "P1 S13" "P5 S05" "P7 S06"; do set -- $x; step "대본_$2" node customer.mjs "r$n-$1-$2-1" --script "scripts/$2.json"; grep -q PASSED "$N/대본_$2.log" || say "대본_$2 판정" 틀림 "PASSED가 아님"; done; }; [ "$F" = short ] || step vcflow node vcflow.mjs; fi
[ "$F" = short ] && exit 0   # short: 앞에서 돌지 않은 화면 API 비교와 대본만. 나머지는 이 커밋에서 보지 않은 것이다
step normal env VC_BACKEND=http://127.0.0.1:8289 node "$H/../sec_env/normal.mjs" "$N/normal.json"
step opscheck python3 opscheck.py run "$N/ops.json"
step integrity python3 verify.py all "$N/integrity.json"
