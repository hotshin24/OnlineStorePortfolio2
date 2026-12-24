#!/bin/bash
# 가상 고객 시험 환경. 화면 시험 환경(frontend/e2e/scripts/env.sh)의 시험 전용 키·계정을 그대로 쓰고 이름과 포트만 다르게 한다
VC_CODE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_MAIN="$(cd "$VC_CODE/../.." && pwd)"; VC="${VC_DATA:-$HOME/OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc}"   # 코드는 저장소, 기록·백업·코드 복사본은 저장소 밖
export E2E_DB_CONTAINER=shop-vc E2E_DB_PORT=3337 E2E_BACKEND_PORT=8289 E2E_CUSTOMER_PORT=3289 E2E_ADMIN_PORT=5289
export E2E_BACKEND_DIR="$VC/src/backend" E2E_OUTPUT_DIR="$VC/out"
[ -f "$VC/src/frontend/e2e/scripts/env.sh" ] && . "$VC/src/frontend/e2e/scripts/env.sh" || . "$REPO_MAIN/frontend/e2e/scripts/env.sh"
export VC VC_CODE REPO_MAIN SHOP_MEDIA_ROOT="$VC/out/media"
# 시험 환경이라고 밝혀야 가짜 외부 업체로 뜬다 (STB-48. 없으면 운영으로 보고 시작을 거절). 시연 서버로 띄울 때는 demo
export SHOP_ENVIRONMENT="${VC_ENVIRONMENT:-test}"
# AI는 가짜 모델이 기본(정하지 않으면 꺼진 채로 뜬다). 유료는 db.sh start paid만 바꾼다. 백엔드는 이 컴퓨터에서만 열리게 한다
export SHOP_AI_MODEL_MODE=FAKE SHOP_AI_PAID_ENABLED=false SERVER_ADDRESS=127.0.0.1
# 가상 고객 시험은 이 DB에서만 켜진다(다른 DB면 백엔드가 뜨지 않음). 시험 결과 화면은 runs를 읽기만 한다
export SHOP_AI_VIRTUAL_CUSTOMER_DB="$MYSQL_HOST:$MYSQL_PORT" SHOP_AI_TEST_RECORDS_DIR="$VC/runs" SHOP_AI_ENVIRONMENT_NM="가상 고객 shop-vc"
