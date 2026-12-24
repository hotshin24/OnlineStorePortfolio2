#!/bin/bash
# 차례를 잡기 전에 할 확인 (Docker 없음). 사용: pre.sh <커밋>. 통과하면 round.sh가 여기서 만든 코드 복사본과 컴파일 결과를 그대로 쓴다
set -uo pipefail; H="$(cd "$(dirname "$0")" && pwd)"; . "$H/env.sh"; C="$(git -C "$H" rev-parse --short=8 "$1^{commit}")" || exit 1; bad=0; L="$VC/pre.log"; : > "$L"; cd "$H"
t() { local n="$1"; shift; if "$@" >> "$L" 2>&1; then echo "됨    $n"; else echo "막힘  $n ($(tail -1 "$L" | cut -c1-140))"; bad=1; fi; }
free() { for p in 3337 8289 3289 5289; do lsof -nP -t -iTCP:$p -sTCP:LISTEN && { echo "포트 $p를 누가 씀"; return 1; }; done; return 0; }
src() { local o; o="$(cat "$VC/src/COMMIT" 2>/dev/null || echo 없음)"; [ "$o" = "$C" ] && return 0; [ -d "$VC/src" ] && mv "$VC/src" "$VC/src_${o:0:8}_$(date +%H%M%S)"; [ -d "$VC/out" ] && mv "$VC/out" "$VC/out_${o:0:8}_$(date +%H%M%S)"; mkdir -p "$VC/src" "$VC/out"; git -C "$REPO_MAIN" archive "$C" backend db frontend compose.yaml | tar -x -C "$VC/src" && echo "$C" > "$VC/src/COMMIT"; }
self() { for f in toolcheck finder finder_flow blind board talk moretools newcheck contest voice; do python3 $f.py --test || return 1; done; python3 fill.py --check && python3 grade_test.py && for f in runner engine verdict integration; do node ${f}_test.mjs || return 1; done; bash guard_test.sh; }
t "외장 SSD, 1번의 시작 확인" test -f "$VC/GO"; t "디스크 15GB 이상" test "$(df -g "$HOME" | awk 'END{print $4}')" -ge 15; t "스왑 7GB 아래" bash -c "sysctl -n vm.swapusage | awk '{gsub(/M/,\"\",\$6); exit !(\$6 < 7168)}'"; t "포트 4개가 비어 있음" free; t "자체 시험과 표·칸 이름" self; t "코드 복사본 $C" src
for f in "$H"/*.sh "$H"/../sec_env/*.sh; do bash -n "$f" || bad=1; done; for f in "$H"/*.mjs "$H"/../sec_env/*.mjs; do node --check "$f" || bad=1; done
comp() { mkdir -p "$E2E_BACKEND_DIR/src/test/java/com/shop/demo"; cp "$H/java/VcToolDump.java" "$E2E_BACKEND_DIR/src/test/java/com/shop/demo/" && cd "$E2E_BACKEND_DIR" && nice -n 10 bash ./gradlew -q testClasses; }
t "서버와 시험 코드 컴파일 (VcToolDump 포함)" comp; t "고객 앱 꾸러미" bash -c "cd '$VC/src/frontend/customer' && { [ -d node_modules ] || nice -n 10 npm ci --no-audit --no-fund --silent; }"
[ $bad = 0 ] && echo "차례를 잡아도 됨: ${C:0:8}" || echo "막힌 것을 고친 뒤 차례를 잡을 것 ($L)"; exit $bad
