# C36-036: 기존 도구로 shop_try 자료 준비

실행자는 1번. 이 문서는 명령 인계이며 실제 DB 생성·기능 검증 성공 기록이 아니다.
DB·접속 계정·인증은 1번이 환경으로 전달한다. .env나 로그인 파일을 읽거나 값을 출력하지 않는다.
8402가 쓰는 사본 DB의 host/port가 맞는지 먼저 확인한다. 기존 자료·볼륨을 지우지 않는다.

## 결제 예외 3건

기존 DemoOrders의 exceptions(members,today)를 독립 옵션으로 연결했다. 새 생성기는 없다.
전체 demoOrders는 `주문이 이미 …건 있습니다`로 막히므로 사본에서 전체 실행하지 않는다.
다음은 backend 디렉터리에서 실행한다. 비밀번호가 명령 인자나 로그에 들어가지 않는다.

```sh
cd /Users/shz/OnlineStorePortfolio2-data/s36/wt/backend
: "${MYSQL_HOST:?1번이 사본 DB 호스트 제공}"
: "${MYSQL_PORT:?1번이 사본 DB 포트 제공}"
: "${MYSQL_USER:?1번이 사본 앱 계정 제공}"
: "${MYSQL_PASSWORD:?1번이 사본 앱 비밀번호 제공}"
env MYSQL_DATABASE=shop_try SHOP_ENVIRONMENT=test SPRING_FLYWAY_ENABLED=false SHOP_AI_PAID_ENABLED=false SHOP_AI_MODEL_MODE=OFF ./gradlew --offline --no-daemon demoOrders --args="exceptions --spring.datasource.url=jdbc:mysql://${MYSQL_HOST}:${MYSQL_PORT}/shop_try?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&forceConnectionTimeZoneToSession=false&allowPublicKeyRetrieval=true&useSSL=false --spring.flyway.enabled=false --shop.batch.scheduling.enabled=false --shop.ai.model.mode=OFF --shop.ai.model.paid-enabled=false"
```

이 명령은 8402 HTTP API가 아니라 같은 DB에 별도 Spring 컨텍스트로 접속한다.
임의 포트의 서버가 잠시 켜지고 finally에서 ctx.close()로 닫힌다. 실행 전 서버대장 기록, 종료 뒤 닫힘 확인.
로컬 36번은 실행하지 않는다. Gradle 캐시가 없으면 offline 실패를 그대로 인계한다.
Flyway를 끄므로 이미 8402와 같은 스키마·데모 자료가 있어야 한다. 스키마 검사를 끄지 않는다.
활성 데모 회원 최소 4명, 구매 가능한 상품·가격·센터 재고, 기존 데모 관리자/배치 계정이 필요하다.
가짜 PG 결과를 준비하고 실제 주문·결제·취소 서비스와 조회/재시도 처리기를 호출한다.
결과 불명 결제 1건, 취소 재시도 한도 1건, 취소 결과 불명 조회 한도 1건을 만든다.
각 처리기가 MANUAL_CHECK_REQUIRED_YN을 확인하며 실패하면 required 사례 누락으로 종료 실패한다.
성공 로그는 `데모 주문:`에 주문=3, 결과 불명 조회=1, 취소 재시도 한도=1, 취소 결과 불명=1이어야 한다.
실패 문장 `결과 불명 결제가 예외로 올라가지 않음`, `실패 취소가 예외로 올라가지 않음`,
`결과 불명 취소가 예외로 올라가지 않음`과 종료 코드를 실행 번호·커밋과 함께 보관한다.
실패 중에도 앞선 주문은 남는다. 자동 재실행·자동 삭제하지 말고 기존 예외를 먼저 조회한다.
재실행은 중복 주문을 만든다. PG 대본은 프로세스 메모리이므로 8402의 후속 PG 조회 결과는 별도다.
전체 배치 조회는 사본의 기존 미처리 결제도 처리할 수 있다. 버려도 되는 사본에서만 실행한다.
8402 관리자 결제 예외 목록에서 새 결제 번호·세 가지 유형을 재조회한 뒤 현장 시험에 넘긴다.

## 한도 SKU와 출발 전 취소 자료

F007은 기존 `옆자리.md`의 C36-035 명령 그대로 실행한다(8402/shop_try 제한).
이 명령은 상품 심사 상태·재고·계정 준비도 포함한다. 승인된 계획과 전용 인증 전송 모듈이 필요하다.
SINGLE/SET 각각 공개 첫 100상품에서 유효 한도 2·센터1 가용재고5를 공개 API로 재확인한다.
출력 원장의 environment.E2E_F007_LIMITED_SKUS가 두 항목일 때만 F007 시험에 제공한다.
sessions/paymentCreation=blocked와 종료2는 기존 API 도구의 한계다. DB 도구의 성공과 분리한다.
결제 예외 번호를 계획에 넣어도 paymentCreation 차단 표시는 자동 해제되지 않는다.
F019 번호는 기존 문서의 과거 이름과 혼재하므로 기능명·시험명으로 인계한다.
필요한 경우 위 명령의 `exceptions`만 `undo`로 바꾸면 기존 undoCases의 출발 전 되돌리기 2건을 추가한다.
undo는 결제 예외나 구매 한도 자료를 만들지 않는다. 역시 반복 실행하면 추가된다.
