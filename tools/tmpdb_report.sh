#!/bin/bash
# 시험용 DB 점검: 주인 없는 볼륨, 기한이 지난 DB, 큰 볼륨을 보인다. 아무것도 지우지 않는다.
# 규칙: docs/작업규칙_공용폴더와_브랜치.md "시험용 DB와 Docker 볼륨 정리"
set -u
today=$(date +%F)
echo "내장 디스크 여유: $(df -g /System/Volumes/Data | tail -1 | awk '{print $4}')GiB"
echo "[연결되지 않은 볼륨]"; docker volume ls -qf dangling=true | while read -r v; do docker volume inspect "$v" --format "  {{.Name}} 만듦 {{.CreatedAt}}"; done
echo "[기한이 지난 DB]"
docker ps -aq --filter label=shop.expires | while read -r c; do
  docker inspect "$c" --format '{{.Name}} {{index .Config.Labels "shop.owner"}} {{index .Config.Labels "shop.purpose"}} {{index .Config.Labels "shop.expires"}}'
done | awk -v t="$today" '$NF < t {print "  " $0}'
echo "[1GB가 넘는 볼륨]"; docker system df -v 2>/dev/null | awk '/^VOLUME NAME/{f=1;next} /^Build cache/{f=0} f && NF==3 && $3 ~ /GB$/ {print "  " $1, $3, "연결", $2}'
