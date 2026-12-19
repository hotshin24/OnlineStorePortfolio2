#!/bin/bash
# 화면 테스트 DB (구현 IM-841 A): 로컬 db/init/01-accounts.sh와 같은 두 계정, 저장 암호화는 켜지 않는다(ddl/verify.py와 같음)
mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
GRANT ALL PRIVILEGES ON \`$MYSQL_DATABASE\`.* TO '$MYSQL_USER'@'%' WITH GRANT OPTION;
CREATE USER IF NOT EXISTS '$SHOP_APP_USER'@'%' IDENTIFIED BY '$SHOP_APP_PASSWORD';
SQL
