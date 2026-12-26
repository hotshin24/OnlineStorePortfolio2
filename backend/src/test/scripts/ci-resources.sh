#!/usr/bin/env bash
# CI 전용: 명령 인수/환경 변수 없이 자원과 프로세스 식별자만 기록한다.
set -u
while :; do
  date -u '+%Y-%m-%dT%H:%M:%SZ'
  free -m
  df -h / /tmp
  ps -C java -o pid,ppid,rss,etime,comm || true
  docker ps -a --format '{{.ID}} {{.Image}} {{.Status}}' || true
  docker stats --no-stream --format '{{.ID}} {{.MemUsage}} {{.CPUPerc}}' || true
  sleep 60
done
