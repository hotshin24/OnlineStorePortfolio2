#!/bin/bash
# 멈춘 MySQL 볼륨을 외장에 복사한다: archive.sh <이름> <데이터 볼륨> [키 볼륨]. 원본은 읽기 전용으로만 붙인다.
set -euo pipefail
N=$1; V=$2; KV=${3:-}; D="/Volumes/Extreme SSD/fastcampus/db_archive"; K=~/OnlineStorePortfolio2-data/db_keys
[ -z "$(docker ps -q --filter volume=$V)" ] || { echo "$V 를 쓰는 DB가 켜져 있어 멈춤"; exit 1; }
[ ! -e "$D/$N.tar" ] || { echo "$N.tar 이미 있음"; exit 1; }
date "+%T 복사 시작 $N"
docker run --rm --network none --cpus 1.5 -v "$V:/v:ro" -v "$D:/out" alpine:latest sh -c "cd /v && tar -cf /out/$N.tar.part . && find . -type f | wc -l > /out/$N.files"
[ -z "$KV" ] || { docker run --rm --network none -v "$KV:/v:ro" -v "$K:/out" alpine:latest tar -C /v -cf /out/$N.keyring.tar .; chmod 600 $K/$N.keyring.tar; }
mv "$D/$N.tar.part" "$D/$N.tar"
( cd "$D" && nice openssl dgst -sha256 -r $N.tar > $N.tar.sha256 )
date "+%T 끝 $(ls -l "$D/$N.tar" | awk '{print $5}') $(cut -c1-16 "$D/$N.tar.sha256")"
