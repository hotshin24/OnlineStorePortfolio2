#!/bin/bash
# 볼륨을 처음 만들 때 한 번 실행된다 (시스템 결정 SY-29 A, 2026-12-17 구현).
# 소유 계정(MYSQL_USER = .env의 MYSQL_OWNER_USER): 테이블·프로시저·이벤트를 만드는 Flyway 전용. 앱 계정에 권한을 나눠 줄 수 있다.
# 앱 계정(SHOP_APP_USER = .env의 MYSQL_USER): 여기서는 만들기만 하고, 권한은 Flyway 콜백 db/callback/afterMigrate__app_grants.sql이 준다.
mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
GRANT ALL PRIVILEGES ON \`$MYSQL_DATABASE\`.* TO '$MYSQL_USER'@'%' WITH GRANT OPTION;
CREATE USER IF NOT EXISTS '$SHOP_APP_USER'@'%' IDENTIFIED BY '$SHOP_APP_PASSWORD';
ALTER TABLESPACE mysql ENCRYPTION = 'Y';
SQL
