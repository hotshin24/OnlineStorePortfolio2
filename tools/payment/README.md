# 테스트 결제 대조와 웹훅 모의

Python 3 표준 라이브러리와 기존 MySQL 8 클라이언트를 사용한다. 추가 설치·DB 시작은 하지 않는다.
운영자가 테스트 결제 뒤 결제번호 하나로 조회한다. 제품 코드·DB 구조는 바꾸지 않는다.
키나 비밀번호는 명령행에 넣지 않고 실행 환경으로만 주입한다. `.env` 파일은 읽지 않는다.

필수 환경 변수: `SHOP_TOSS_SECRET_KEY`(test_sk_/test_gsk_),
`MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_USER`, `MYSQL_DATABASE`, `MYSQL_PWD`.
DB 계정은 대상 테이블의 SELECT만 허용된 검수용 계정을 사용한다.
MySQL 설정 파일을 읽지 않으며 연결 값과 오류 원문을 출력하지 않는다.
원격 DB 연결의 TLS 설정은 운영 환경에서 별도 확인해야 한다.

```sh
python3 -B tools/payment/toss_audit.py 20261226-ABCDEF001
python3 -B -m unittest discover -s tools/payment -p 'test_*.py'
```

기본 실행: 토스 주문번호 조회 1회 + 한 읽기 전용 일관 스냅샷의 DB 조회.
결제번호는 토스 orderId이며 우리 주문번호와 구분한다.
금액·상태·완료 취소 금액과 거래번호를 자동 대조하고, 주문·처리 정보·재고 확보·
주문 전체 환불 요청·결제별 취소·주문 전체 매출 원장을 함께 출력한다.
매출은 결제 승인액과 항상 같지 않으며 인식 시점·배송비·반품에 따라 운영자 판독이 필요하다.
`matches`는 자동 대조한 항목만 뜻하며 전체 자료 무결성 판정이 아니다.
출력에는 결제/취소 식별값이 있으므로 검수 자료로만 보관한다. 키·카드·계좌·고객 정보는 출력하지 않는다.
종료 코드: 0 자동 대조 일치, 1 불일치, 2 실행/모의 처리 확인 실패.

웹훅 모의는 **검수용 테스트 서버에서만** 운영자가 실행한다.
`SHOP_TOSS_AUDIT_BASE_URL`에 검수 서버 HTTPS 기본 주소를 주입한다.
수신 서버에 서명 키가 설정되어 있으면 같은 `SHOP_TOSS_WEBHOOK_SECURITY_KEY`를 주입한다.

```sh
python3 -B tools/payment/toss_audit.py 20261226-ABCDEF001 --send-webhook --wait-seconds 90
```

모의는 읽기 전용이 아니다. 수신함에 기록되고 서버 배치가 주문·결제 등 후속 상태를 바꿀 수 있다.
사전 대조가 맞고 DB 연결 구분이 PG_TEST인 토스 결제만 보낸다.
조회한 Payment 객체를 PAYMENT_STATUS_CHANGED의 data로 감싸 실제 수신 경로에 POST한다.
HTTP 성공만으로 통과하지 않는다. 전송번호가 같은 수신함의 APPLIED 또는 ALREADY_APPLIED 처리를
기다린 다음 토스 재조회와 DB를 대조한다. 처리 배치는 이 도구가 강제 실행하지 않는다.
동일 이벤트가 이미 수신된 경우 서버 중복 제거로 새 전송번호 행이 생기지 않을 수 있다.
그때는 시간 만료로 미확인 처리하며 기존 행의 중복 건수와 서버 PG 조회 로그를 별도로 확인한다.
토스 재조회와 DB 스냅샷은 서로 다른 시각이므로 동시 취소가 있으면 다시 대조해야 한다.
이 모의만으로 서버 내부 PG 호출을 입증하지 않는다. 서버 시험 PaymentBatchTest 및 PG 조회 로그를 함께 본다.
실제 토스 웹훅 수신·토스 재시도·외부 네트워크 전달은 확인하지 못한다.

형식 근거: 제공된 공식 문서 사본 `s41/jobs/토스문서/reference_using-api_webhook-events.md`,
`reference.md`, `reference_using-api_security.md`. 외부 문서/네트워크 조회는 하지 않았다.
로컬 시험은 메모리 대역만 사용한다. 실제 API/DB/수신 주소 실행은 총괄 담당이다.
