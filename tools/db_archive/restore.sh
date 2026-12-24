#!/bin/bash
# 외장 복사본을 새 볼륨에 되살리고 원본 볼륨과 파일마다 대조한다: restore.sh <이름> <새 볼륨> [원본 볼륨]
set -uo pipefail
N=$1; V=$2; O=${3:-}; D="/Volumes/Extreme SSD/fastcampus/db_archive"; T=${TARFILE:-$D/$N.tar}; K=~/OnlineStorePortfolio2-data/db_keys
date "+%T 되살리기 시작 $N"
docker volume create --label shop.owner=1 --label shop.purpose=restore-check --label shop.expires=2026-12-25 "$V" >/dev/null
docker run --rm --network none --cpus 2 -v "$V:/v" -v "$(dirname "$T"):/in:ro" alpine:latest tar -C /v -xpf "/in/$(basename "$T")" || { echo "풀기 실패"; exit 1; }
if [ -f "$K/$N.keyring.tar" ]; then docker volume create --label shop.expires=2026-12-25 "$V-keyring" >/dev/null; docker run --rm --network none -v "$V-keyring:/v" -v "$K:/in:ro" alpine:latest tar -C /v -xpf "/in/$N.keyring.tar"; fi
if [ -n "$O" ]; then docker run --rm --network none --cpus 2 -v "$V:/a:ro" -v "$O:/b:ro" alpine:latest sh -c 'diff -rq /a /b > /tmp/d 2>&1; r=$?; echo "파일 $(find /a -type f | wc -l)개 / 원본 $(find /b -type f | wc -l)개, 다른 것 $(wc -l < /tmp/d), 종료 $r"; head -5 /tmp/d'; fi
date "+%T 되살리기 끝 $N"
