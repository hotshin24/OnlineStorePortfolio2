#!/bin/bash
# newMember로 방금 만든 회원만 임직원으로 바꾼다. 월 자료는 INSERT만 하며 기존 마감을 열지 않는다.
set -euo pipefail
if [ "${CI:-}" != true ] || [ "${E2E_PREPARE_ACCEPT_FIXTURES:-}" != true ] || [ -z "${E2E_DB_CONTAINER:-}" ]; then
  echo 'accept 새 DB 전용 준비입니다' >&2; exit 1
fi
member_no="${1:-}"
if [[ ! "$member_no" =~ ^[a-zA-Z0-9_-]+$ ]]; then echo '회원번호 형식 오류' >&2; exit 1; fi
. "$(dirname "$0")/env.sh"
if [ "$(docker inspect --format '{{ index .Config.Labels "com.monowave.e2e" }}' "$E2E_DB_CONTAINER")" != fresh ]; then
  echo 'db.sh가 만든 시험 컨테이너가 아닙니다' >&2; exit 1
fi
docker exec -i "$E2E_DB_CONTAINER" mysql -u"$MYSQL_OWNER_USER" -p"$MYSQL_OWNER_PASSWORD" shop <<SQL
START TRANSACTION;
UPDATE MBR_MEMBER_ELIGIBILITY e JOIN MBR_MEMBER m ON m.MEMBER_ID=e.MEMBER_ID
SET e.EMPLOYEE_YN='Y', e.EMPLOYEE_VERIFIED_AT=NOW(6),
 e.EMPLOYEE_REVERIFICATION_DUE_DT=DATE_ADD(CURRENT_DATE, INTERVAL 1 YEAR),
 e.EMPLOYEE_COMPANY_EMAIL_HASH=UNHEX(SHA2(CONCAT('accept-employee-',m.MEMBER_NO),256))
WHERE m.CREATED_AT >= DATE_SUB(NOW(), INTERVAL 5 MINUTE) AND m.MEMBER_NO='$member_no' AND e.EMPLOYEE_YN='N';
INSERT INTO INV_MONTHLY_CLOSING (CLOSING_YM, MONTHLY_CLOSING_STATUS_CD, CREATED_BY_TYPE_CD, CREATED_BY)
VALUES ('200001','OPEN','SYSTEM','ACCEPT_SYNTHETIC');
INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY)
VALUES ('200001','SYSTEM','ACCEPT_SYNTHETIC');
COMMIT;
SQL
