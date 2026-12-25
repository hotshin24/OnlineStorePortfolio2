#!/bin/sh
# 무대에서: 따로 둔 서버와 DB에서 한 번 돌리고 그 결과로 화면의 점을 켠다. sh tools/live.sh RACE | DUPLICATE
# 앞서 chaos.sh up이 끝나 있어야 한다. CHAOS는 장애 시험 도구가 있는 작업 트리, CHAOS_DATA는 결과 폴더
set -e
D=$(cd "$(dirname "$0")/.." && pwd); CHAOS=${CHAOS:-$HOME/OnlineStorePortfolio2-data/s14/wt}; export CHAOS_DATA=${CHAOS_DATA:-$HOME/OnlineStorePortfolio2-data/s14/run}
touch "$CHAOS_DATA/.live"
bash "$CHAOS/tools/resilience/chaos.sh" demo "$1" || true
f=$(find "$CHAOS_DATA" -maxdepth 1 -name "$1_*.json" -newer "$CHAOS_DATA/.live" | sort | tail -1)
[ -n "$f" ] || { echo "새 결과가 없음. 화면은 미리 잰 결과로 남음"; exit 1; }
python3 "$D/tools/run_result.py" "$1" "$CHAOS_DATA" "$(cd "$D/media" && pwd -P)" "$(basename "$f")"
