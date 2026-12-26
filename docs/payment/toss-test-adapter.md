# 토스 테스트 서버 어댑터

기본은 FAKE다. `SHOP_PAYMENT_PG_CLIENT=toss-test`일 때만 토스 테스트 연결을 등록한다.
`SHOP_TOSS_SECRET_KEY`는 `test_sk_` 또는 `test_gsk_` 접두사가 필요하며 `live`를 포함하면 시작을 거절한다.
`SHOP_ENVIRONMENT=production`도 시작을 거절한다. 비밀값은 저장소에 넣지 않는다.
`SHOP_TOSS_WEBHOOK_SECURITY_KEY`는 선택 사항이다. 설정하면 토스 웹훅의 본문·서명·전송 시각을 검증한다.

- 회원: `GET /api/members/payments/pg-config` → `{pg: "FAKE" | "TOSS_TEST"}`.
- 관리자: `GET /api/admin/pg-settings/environment`, `PAY_PG_SETTING/READ` 권한.
- 관리자 응답: `pg`, `counts`, `countSource`, `connection`.
- `counts[]`: `pgCd`, `pgEnvironmentCd`, `approvalCount`, `failureCount`, `cancelCount`, `webhookCount`, `lastApprovalAt`, `lastFailureAt`.
- 건수는 저장된 결제·취소 행의 현재 상태 기준이다. 실패 건수에는 결제 실패와 취소 실패가 포함된다.
- 웹훅 건수는 PG 코드와 결제번호가 맞는 수신함 행 수이며, 미매칭·중복 수신 횟수는 포함하지 않는다.
- `connection`: 마지막 HTTP 성공·실패 시각과 상태. 현재 프로세스 기준이며 재시작하면 초기화된다. FAKE는 `LOCAL_FAKE`다.

새 결제는 선택한 환경을 기록한다. 기존 결제의 승인·조회·취소는 저장된 환경으로 고른다.
토스 모드에서 새 결제의 PG 업체가 `TOSS_PAYMENTS`가 아니면 연결을 거절한다.
승인과 취소에 각각 결제번호와 취소번호를 멱등키로 사용한다.
취소 이유 끝에 취소번호를 붙이고 조회 응답에서 해당 취소를 찾는다. 찾지 못하면 기존 환불 처리기가 같은 번호로 재시도한다.
연결과 응답 제한은 각각 10초이며 리다이렉트는 따라가지 않는다.
시간 초과·5xx·형식 오류·응답 불일치는 결과 불명, 명확한 요청 거절은 실패로 전달한다.
이미 처리된 요청은 조회로 확인한다. 고객 이름·전화·이메일은 전송하지 않는다.

## 검증과 남은 범위

문서 근거는 1번이 제공한 `s41/jobs/토스문서/` 사본이다. 외부 문서를 다시 받지 않았다.
로컬 HTTP 서버 시험은 `com.shop.payment.pg` 패키지에 있으며 실제 토스 주소를 호출하지 않는다.
DB·Docker·전체 빌드·실제 토스 호출은 로컬에서 실행하지 않는다. 시험 실행과 DB 매퍼 검증은 GitHub에서 필요하다.
테스트 API의 분당 100건 한도는 호출 운영에서 지켜야 하며, 여러 서버를 묶는 호출 제한기는 추가하지 않았다.
멱등키 유효기간은 15일이다. 장기간 결과 불명 거래의 재처리는 별도 확인이 필요하다.
승인 전 카드 식별값과 인증 방식은 문서에 확실한 대응이 없어 어댑터에서 만들지 않는다([확인 필요]). 기존 서비스의 기본 처리는 유지한다.
취소 전표는 Payment의 receipt.url을 전달한다. 취소별 별도 전표 URL은 [확인 필요]다.
실제 키의 승인·부분 취소·웹훅 전달과 화면 통합은 1번·독립 검증 담당의 확인이 필요하다.

## 키 종류와 C41-012 확인

`SHOP_TOSS_CLIENT_KEY`도 실행 환경에 주입한다. sk/ck 또는 gsk/gck 쌍만 허용한다.
pg-config는 TOSS_TEST에서만 clientKey를 보내며 availablePaymentMethods, availableEasyPayProviders를 함께 보낸다.
애플페이는 applePayRequiresSafari=true로 표시한다. 테스트 모드에서 카카오페이·페이코는 목록에서 제외한다.
승인 응답의 실제 카드/간편결제와 제공사를 저장한다. 할인 조건 검사는 최초 선택과 PG 응답을 먼저 대조한다.

운영자 실행: backend에서 `./gradlew --no-daemon tossTestConnectionCheck`.
운영자 확인 도구: 테스트 클래스 경로에서 `com.shop.payment.pg.TossTestConnectionCheck`의 main을 실행한다.
인자는 받지 않으며 키는 위 두 환경 변수로만 읽는다. 실행은 1번이 한다.
없는 주문 조회 1회와 임의의 확인용 결제키를 쓴 잘못된 승인 1회만 보내고, 예상한 거절만 성공으로 판정한다.
응답 원문·키·예외 상세는 출력하지 않는다. 실제 승인은 브라우저 검수가 필요하다.
공식 근거: s38/jobs/토스문서/reference_using-api_api-keys.md, sdk_v2_js_payment.md, direct.md.
