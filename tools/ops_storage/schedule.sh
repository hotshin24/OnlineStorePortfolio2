#!/bin/bash
# 바깥 수집기를 이 맥에서 1시간마다(매시 5분) 돌리는 예약 작업(launchd). 사용: schedule.sh show | install | check | remove
#   show     등록할 내용만 보여 준다 (아무것도 바꾸지 않음)
#   install  수집기를 ~/OnlineStorePortfolio2-data/ops 로 복사하고 등록한 뒤 바로 한 번 돌린다
#   check    등록됐는지, 마지막 결과, 잰 것과 재지 못한 것
#   remove   등록을 풀고 plist와 복사한 수집기를 지운다 (수집한 값 storage.json과 기록은 남긴다)
# install은 사용자가 허락한 뒤에만. 내 사용자 계정으로만 돌고 관리자 권한(sudo)을 쓰지 않는다. 로그인해 있을 때만 돈다.
set -euo pipefail
LABEL=shop.ops-storage-collect
OPS="$HOME/OnlineStorePortfolio2-data/ops"; BIN="$OPS/collector"; OUT="$OPS/storage.json"; LOG="$OPS/collect.log"
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"; DOMAIN="gui/$(id -u)"
HERE="$(cd "$(dirname "$0")" && pwd)"
PY="${OPS_PYTHON:-$(command -v python3)}"; DOCKER_DIR="$(dirname "$(command -v docker || echo /usr/local/bin/docker)")"
ARGS=(--db shop-mysql --sessions "$HOME/OnlineStorePortfolio2-data" "/Volumes/Extreme SSD/fastcampus/db_archive" "/Volumes/Extreme SSD/fastcampus/기록보존/시연DB")

plist() {
  echo '<?xml version="1.0" encoding="UTF-8"?>'
  echo '<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">'
  echo "<plist version=\"1.0\"><dict><key>Label</key><string>$LABEL</string><key>ProgramArguments</key><array>"
  for a in "$PY" -B "$BIN/ops_storage/collect.py" "$OUT" "${ARGS[@]}"; do echo "  <string>$a</string>"; done
  echo "</array><key>EnvironmentVariables</key><dict><key>PATH</key><string>$DOCKER_DIR:/usr/bin:/bin</string></dict>"
  echo "<key>StartCalendarInterval</key><dict><key>Minute</key><integer>5</integer></dict><key>RunAtLoad</key><true/><key>ProcessType</key><string>Background</string><key>LowPriorityIO</key><true/>"
  echo "<key>StandardOutPath</key><string>$LOG</string><key>StandardErrorPath</key><string>$LOG</string></dict></plist>"
}

case "${1:-}" in
  show) plist ;;
  install)
    mkdir -p "$BIN/ops_storage" "$BIN/db_archive" "$(dirname "$PLIST")"
    cp "$HERE/collect.py" "$HERE/sessions.py" "$BIN/ops_storage/"; cp "$HERE/../db_archive/status.py" "$BIN/db_archive/"
    plist > "$PLIST"; plutil -lint "$PLIST"
    launchctl bootout "$DOMAIN/$LABEL" 2>/dev/null || true
    launchctl bootstrap "$DOMAIN" "$PLIST"
    sleep 15; bash "$HERE/schedule.sh" check ;;
  check)
    launchctl print "$DOMAIN/$LABEL" 2>/dev/null | grep -E "state =|runs =|last exit code" || echo "등록되어 있지 않음"
    [ -f "$OUT" ] && "$PY" - "$OUT" <<'P'
import json, sys
d = json.load(open(sys.argv[1])); no = '확인할 수 없음'
print('마지막으로 잰 때', d['collectedAt'])
for x in d['disks']: print(' 디스크', x['code'], '남은 것 %.1fGB' % (x['freeBytes'] / 1e9) if x['available'] else no)
print(' Docker', '잼' if d['docker'] else no)
for x in d.get('files') or []: print(' DB 파일', x['db'], '잼' if x['available'] else no)
for x in d['backup']['places']: print(' 백업 폴더', x['name'], '읽음' if x['available'] else no)
for x in d.get('health') or []:
    if x['failedSince']: print(' 재지 못함:', x['kind'], x['name'], '언제부터', x['failedSince'], '마지막으로 잰 때', x['lastOkAt'] or '없음')
P
    [ -s "$LOG" ] && { echo "오류 기록:"; tail -5 "$LOG"; } || true ;;
  remove)
    launchctl bootout "$DOMAIN/$LABEL" 2>/dev/null || echo "등록되어 있지 않았음"
    rm -f "$PLIST" "$BIN/ops_storage/collect.py" "$BIN/ops_storage/sessions.py" "$BIN/db_archive/status.py"; rmdir "$BIN/ops_storage" "$BIN/db_archive" "$BIN" 2>/dev/null || true
    launchctl print "$DOMAIN/$LABEL" >/dev/null 2>&1 && echo "아직 남아 있음" || echo "등록을 풀었음" ;;
  *) echo "사용: schedule.sh show | install | check | remove"; exit 2 ;;
esac
