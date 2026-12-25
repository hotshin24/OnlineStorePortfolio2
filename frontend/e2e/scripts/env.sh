#!/bin/bash
# 화면 테스트 환경 (구현 IM-840~IM-845). 포트는 로컬 개발(3306·8089·3001·5173)과 겹치지 않는 값.
# 키는 백엔드 테스트 설정(backend/src/test/resources/config/application.yml)과 같은 테스트 전용 값이다.
E2E_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO="$(cd "$E2E_DIR/../.." && pwd)"
export E2E_DIR REPO
export E2E_BACKEND_DIR="${E2E_BACKEND_DIR:-$REPO/backend}"   # 로컬에서 다른 계정 Gradle과 겹치면 복사본 폴더를 줄 수 있다
export E2E_DB_CONTAINER="${E2E_DB_CONTAINER:-shop-e2e}"
export MYSQL_HOST=127.0.0.1 MYSQL_PORT="${E2E_DB_PORT:-3317}" MYSQL_DATABASE=shop
export MYSQL_ROOT_PASSWORD=e2e-root MYSQL_OWNER_USER=shop_owner MYSQL_OWNER_PASSWORD=e2e-owner MYSQL_USER=shop_app MYSQL_PASSWORD=e2e-app
export SHOP_CRYPTO_ENC_KEY_1='/t+qGAUwNp5CXsRDVEGADsexsA9ndsDPoXfz9rw1uQY='
export SHOP_CRYPTO_HMAC_KEY_1='gL1H5A97MwlYf4lWqF0FuCD/fv3Pq0fSuq2vZDKK3cI='
export SHOP_CRYPTO_CI_HMAC_KEY='5HnQE7TDGrPrDpfbJQ0zwgqH1W1Vp8N977e9DCalD5g='
export SHOP_CRYPTO_PROOF_KEY_1='XwIUDiLa5/g9NV3UCxczP6f2ozPvFvEovmkiELQpdkI='   # 시험 전용. 승인한 협력사 계좌의 확인 (WC-457 A)
export SHOP_JWT_MEMBER_KEY='DJ9UJWcB1ztvYXFZ7/D7kO22DWbOzR7iE41GzzOxGmU='
export SHOP_ADMIN_COOKIE_SECURE=false SHOP_MEMBER_COOKIE_SECURE=false   # WebKit은 http의 Secure 쿠키를 받지 않음
export SHOP_ENVIRONMENT=test   # 없으면 백엔드가 운영으로 보고 가짜 업체로는 켜지지 않는다 (STB-48)
export SHOP_PICKUP_CREATE_ENABLED=true   # 회수 요청 만들기는 기본이 꺼짐 (분실 환불의 확인이 끝날 때까지). 화면 시험에서는 켠다
export SHOP_MEDIA_ROOT="$E2E_DIR/.media"
export SHOP_DEMO_IMAGE_PLACEHOLDER=true
export E2E_BACKEND_PORT="${E2E_BACKEND_PORT:-8189}" E2E_CUSTOMER_PORT="${E2E_CUSTOMER_PORT:-3189}" E2E_ADMIN_PORT="${E2E_ADMIN_PORT:-5189}"
export BACKEND_URL="http://127.0.0.1:$E2E_BACKEND_PORT"
# 결과 폴더: CI는 저장소 안(올림), 로컬은 임시 폴더 (작업 폴더가 exFAT라 한글 폴더 이름을 지우지 못함)
if [ -z "${CI:-}" ]; then export E2E_OUTPUT_DIR="${E2E_OUTPUT_DIR:-${TMPDIR:-/tmp}/monowave-e2e}"; fi
