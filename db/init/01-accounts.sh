#!/bin/bash
# 볼륨을 처음 만들 때 한 번 실행된다 (시스템 결정 SY-29 A, 2026-12-17 구현).
# 소유 계정(MYSQL_USER = .env의 MYSQL_OWNER_USER): 테이블·프로시저·이벤트를 만드는 Flyway 전용. 앱 계정에 권한을 나눠 줄 수 있다.
# 작업 계정(SHOP_JOB_USER)과 운영 조회 계정(SHOP_READER_USER): 여기서는 만들기만 하고, 권한은 백엔드의 DbAccounts가 마이그레이션 뒤에 준다 (STB-117).
# 앱 계정(SHOP_APP_USER = .env의 MYSQL_USER): 여기서는 만들기만 하고, 권한은 Flyway 콜백 db/callback/afterMigrate__app_grants.sql이 준다.
mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
GRANT ALL PRIVILEGES ON \`$MYSQL_DATABASE\`.* TO '$MYSQL_USER'@'%' WITH GRANT OPTION;
CREATE USER IF NOT EXISTS '$SHOP_APP_USER'@'%' IDENTIFIED BY '$SHOP_APP_PASSWORD';
$([ -n "$SHOP_JOB_USER" ] && echo "CREATE USER IF NOT EXISTS '$SHOP_JOB_USER'@'%' IDENTIFIED BY '$SHOP_JOB_PASSWORD';")
$([ -n "$SHOP_READER_USER" ] && echo "CREATE USER IF NOT EXISTS '$SHOP_READER_USER'@'%' IDENTIFIED BY '$SHOP_READER_PASSWORD';")
ALTER TABLESPACE mysql ENCRYPTION = 'Y';
SQL
