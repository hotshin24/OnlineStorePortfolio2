# 대시보드 숫자 대조

읽기 전용 원천 집계와 화면에서 사용하는 API 값을 비교한다. 실제 대조는 담당자가 실행한다. 조회 권한이 없는 필드는 0으로 바꾸지 않고 `견주지 못함`으로 남긴다.

환경 변수로 `NUMBER_BASE_URL`, `NUMBER_ADMIN_COOKIE`(관리자 로그인 쿠키 헤더 전체), `NUMBER_DB_HOST`, `NUMBER_DB_USER`, `NUMBER_DB_NAME`을 제공한다. 비밀번호는 `NUMBER_DB_PASSWORD`, 포트는 `NUMBER_DB_PORT`(기본 3306)를 사용한다. 환경 변수 값은 파일·명령 인자에 기록하지 않으며 쿠키와 원본 오류를 출력하지 않는다. mysql 자식 프로세스에는 MYSQL_PWD로 전달한다. 반드시 SELECT 전용 DB 계정을 사용한다. 실행 명령에 비밀번호나 쿠키 값을 직접 적지 않는다.

```sh
node tools/number_check/check.mjs
```

`NUMBER_DAYS`는 7·28·91 중 하나이며 기본값은 28이다. `NUMBER_TODAY`로 한국 기준일 YYYY-MM-DD를 고정할 수 있다. 기본값은 실행 당시 한국 날짜다. 기준일 전날까지 완료된 기간을 비교한다. 주문·환불의 DATETIME 값이 한국 시각으로 저장된 DB를 전제로 한다.

전체 창고를 볼 수 있는 관리자·DB 계정 조합임을 확인한 경우에만 `NUMBER_ALL_WAREHOUSES=1`을 사용한다. 설정하지 않으면 전체 DB와 담당 창고 API를 같다고 판정하지 않는다. 해당 변수는 권한을 부여하지 않는다.

매출은 ST-14 A의 주문 결제 완료일, ST-17 A의 PG·예치금·적립금 합, ST-20 B의 완료 환불일 차감을 적용한다. 테스트 여부는 현재 회원 구분이 아닌 주문 당시 ORD_MEMBER_ORDER_DETAIL의 ORDER_TEST_ACCOUNT_YN을 사용한다. 순매출이 음수여도 그대로 비교한다. 정책 출처는 tools/pdfgen/policy/stat_content.py의 통계 매출 정의이다.

대조 항목은 주문 건수·결제 수단 합계·완료 환불·순매출과 채널별 순매출, 현재 판매 가능 재고, 품절·품절 임박 수, 현재고와 재고 원장 합계, 출고 요청의 작업 지시 전·창고 작업 중 전체(출발 대기 포함), 확인 중 재고 예외, 최근 14일 창고 출발·운송장 배송 완료, AI 실행 상태·서비스별 실행·테스트/실제 모델 호출 수·종료 비용이다. 매출 집계 누락일은 별도 표시한다. 전체 대시보드의 모든 값을 구현한 도구는 아니다. 상품 순위·관리 분류·취소 반품 비율·시즌 판매액, 물류 기한과 서로 겹치지 않는 작업 중·출발 대기 분리, AI 실제·추정·예약의 세부 분해, PG 승인액의 통계 대응은 이유와 함께 `견주지 못함`으로 표시한다. 원장 보관·이관으로 과거 원장이 빠졌다면 현재고와 원장 합계의 차이는 그 영향도 확인해야 한다.

실행 중인 거래가 있으면 API와 DB의 조회 시점 차이로 차이가 날 수 있다. 각 SQL도 별도 mysql 연결이며 같은 스냅샷이 아니다. 차이를 바로 제품 결함으로 확정하지 않는다. 반환값은 숫자 차이 1, 비교 불가 포함 2, 모두 같음 0이다. 차이와 비교 불가가 함께 있으면 1을 우선한다. 안전 정수 범위를 넘는 API 숫자는 비교하지 않는다.

가짜 응답 자체 시험은 네트워크와 DB에 접속하지 않는다.

```sh
node --test tools/number_check/check.test.mjs
```

## C32-019 추가 산식과 화면 기준

서버 매퍼를 읽거나 복사하지 않고 `extra.mjs`에 원천 SQL을 작성했다. 여러 행을 반환하는 집계는 JSON 한 칸으로 받아 기존 mysql 어댑터를 유지한다. 숫자는 SQL에서 문자열로 직렬화해 JSON 변환 중 정수 정밀도 손실을 피한다.

| 항목 | 원천·산식 | 화면 기준과 제약 |
|---|---|---|
| 채널별 순매출 | 주문 결제 수단 합계와 완료 환불을 각각 주문 채널로 묶어 차감 | 어제까지 7·28·91일. 환불만 있는 채널과 음수도 유지. API 채널 누락은 0으로 숨기지 않음 |
| 품절 | 최초 주문 가능 이력이 있고 정상−예약−할당−안전 재고가 0 이하인 재고 행 | IC-71의 신규 미입고 구분을 유지. 창고별 SKU 행을 각각 셈 |
| 품절 임박 | 위 일반 주문 가능 수량이 1~5인 재고 행 | 창고별 수. 판매 중인 상품만 추리는 부족 상품 목록과는 다름 |
| 작업 지시 전·작업 중 전체 | 출고 요청 READY·WAREHOUSE_WORKING 수 | stages.ready 또는 todo 사용. WAREHOUSE_WORKING은 출발 대기를 포함하며 stages.working과 직접 비교하지 않음 |
| 확인 중 예외 | INV_STOCK_EXCEPTION의 CHECKING 행 수 | 전체 창고 권한을 확인한 경우만 비교 |
| 최근 14일 | DLV_SHIPMENT.SHIPPED_AT 기준 출고 수와 DLV_SHIPMENT_WAYBILL.DELIVERED_AT 기준 운송장 수 | 화면 baseAt 한국 날짜를 포함한 14일. 출고 확정 무효·취소 운송장 제외. 날짜 누락은 비교 불가. 오늘은 조회 시점 차이로 비교 제외 |
| 서비스별 실행 | SYS_AI_RUN을 버전의 AI_AGENT_CD로 묶음. 기존 실행 대조와 같은 비용 책임 실행 조건 | ACCEPTED_AT 기준 선택 기간. 모델 호출 수와 단위가 다름 |
| 모델 호출 | 선택 기간에 접수한 실행의 SYS_AI_MODEL_CALL 행 수. 버전 MODEL_VENDOR_CD=FAKE와 그 외 구분 | 재시도 행과 자식 실행 호출도 포함. 실패 여부와 무관하게 기록된 호출을 셈. 테스트 예산과 테스트 모델은 서로 다른 구분 |

화면 검토 기준은 `origin/s29-three`의 `1be70e1be`이다. `StatsDashboard.tsx`의 상품 상위 5개는 오늘, 취소·반품 비율은 응답의 weekFrom~weekTo 및 주문 수량 5개 이상, 관리 분류는 선택 기간, 시즌은 현재까지 누적이다. `InventoryDashboard.tsx`는 현재 상태를 baseAt 시점으로 표시하며 기한 임박은 sections.dueSoonHours를 표시한다. 따라서 이를 무조건 24시간으로 정하지 않았다. AI 응답 필드는 origin/s29-ai-center의 AiUsagePage.tsx·aiAdmin.ts를 검토했다.

정의 출처는 tools/pdfgen/policy/stat_content.py(ST-14·17·20), tools/pdfgen/inv/data.py(IC-23·71, CHECKING), tools/pdfgen/dlv/data.py(출고 요청 상태, SHIPPED_AT·DELIVERED_AT), tools/pdfgen/aidb/data.py(모델 업체·비용 책임)다. 실제 접속 전에는 위 API의 기간·권한·데이터 상태가 해당 원천 기준과 맞는지 담당자가 확인해야 한다. 같은 값이 나와도 주문 생성 과정의 오류, 누락된 원천 기록, 실제 물리 재고까지 보증하지 않는다.
