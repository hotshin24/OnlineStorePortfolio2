# 1~4차 검수 자료 C33-018

실행 파일은 **`full_review.sql` 하나**다. 자동 마이그레이션이나 운영 시드가 아니며, 직접 지정한 검수 DB에만 넣는다. 현재 자료는 실제 MySQL에서 실행하지 않은 **검증 전** 상태다. 1번이 아래 DB 시험을 먼저 실행해야 한다.

## 선행 조건과 실행

- `full-33`의 V339까지 스키마와 1차 `DemoSeed`가 필요하다. 가짜 회원·관리자·코드·창고·분류와 회원 1의 정상적인 데모 암호문을 그대로 참조한다.
- 앱 정기 작업과 해당 검수 DB의 이벤트를 멈춘 상태에서 실행한다. PG·택배·문자·이메일은 가짜 업체만 연결해야 한다. 실제 고객 자료가 없는 DB인지 1번이 확인한다.
- SQL은 DB 이름 확인값이 없거나, FK 검사가 꺼져 있거나, V339 전이거나, FAKE가 아닌 결제 이력이 있으면 업무 자료 적재 전에 거절한다. 검사용 임시 프로시저 생성은 그보다 앞서 수행한다. 앱 계정 대신 해당 검수 DB의 SQL 적재 권한이 있는 계정으로 실행한다.
- 키·`.env`를 읽거나 새 로그인 계정을 만들지 않는다. 별도 영구 표·DB 칸·권한 정책도 추가하지 않는다.

같은 MySQL 세션에서 아래 확인값을 적고 실행 파일을 읽는다. 접속 자격증명은 이 문서에 넣지 않는다.

```sql
SET @c33_review_database = DATABASE();
SET @c33_review_confirm = 'C33-018-SYNTHETIC-ONLY';
SOURCE /해당_체크아웃/db/demo/full_review.sql;
```

`SOURCE`는 MySQL 클라이언트 명령이다. 다른 SQL 도구에서는 `DELIMITER`를 지원하는 스크립트 실행으로 같은 파일 전체를 읽는다. 호출자가 이미 열어 둔 업무 트랜잭션 안에서 실행하지 않는다.

## 자료 범위

현재 통합 트리의 `backend/src/test/resources/db/testdata/afterMigrate.sql`과 원천 `tools/pdfgen/testdata/rows.py`를 우선 사용했다. `s30-phase4-live2`의 `5dfabdcbe`, `s29-real`의 `8bcd52160`에 있는 예시·시험 자료 목록도 대조했고, 스키마에 맞는 현재 통합 자료를 선택했다. 시험용 인증·세션·로그인·관리자 권한 행은 새로 적재하지 않는다.

| 써 볼 기능 | 대표 표 | 예시 행 수 |
|---|---|---:|
| 쿠폰·할인 정책 | PRM_DISCOUNT_POLICY / PRM_MEMBER_COUPON | 11 / 8 |
| 적립금·예치금 | PAY_POINT_LEDGER / PAY_DEPOSIT_LEDGER | 8 / 3 |
| 상품평 | PRM_REVIEW 및 매체·신고·관리·보상·작성자 스냅샷 | 리뷰 2 |
| 문의·Q&A | CLM_INQUIRY / CLM_PRODUCT_QNA 및 메시지·신청자·첨부 | 7 / 2 |
| 기획전·공지 | PRM_EXHIBITION / PRM_NOTICE 및 표시 페이지·섹션 | 2 / 3 |
| 찜·상품 알림 | MBR_WISHLIST_ITEM / MBR_PRODUCT_NOTIFICATION_REQUEST | 2 / 3 |
| 회수·추적 | DLV_PICKUP_REQUEST / DLV_SHIPMENT_TRACKING_EVENT 및 회수 추적 | 2 / 6 |
| 사고 | DLV_WAYBILL_ACCIDENT 및 회수 운송장 사고·승인 요청 | 배송 사고 2 |
| 임직원·제재 | MBR_MEMBER_ELIGIBILITY / MBR_SANCTION 및 한도·자격 종료 | 5 / 3 |
| 협력사·발주 | SCM_SUPPLIER / SCM_PURCHASE_ORDER 및 발주 품목·서류 | 3 / 5 |
| 생산 | SCM_PRODUCTION_PLAN 및 일정·공장 검사 | 계획 4 |
| 입고·검수 | SCM_RECEIPT / SCM_RECEIPT_INSPECTION 및 줄·원가 | 4 / 2 |
| 선적·통관 | SCM_CARGO_SHIPMENT / SCM_LANDED_COST_CHARGE 및 화물 품목 | 선적 1 |
| 운영자재 | SCM_SUPPLY_ITEM / INV_SUPPLY_STOCK / INV_SUPPLY_LEDGER | 자재 3 |
| 정산 | SCM_SETTLEMENT_MONTHLY_BALANCE 및 매출·VAT·장부·외부 거래·차이 | 월 잔액 3 |

의존하는 상품·주문·결제·재고·이력까지 **179개 표, 예시 919행**이다. 자료에는 정상·대기·반려·차이가 있는 상태가 함께 있다. 모든 업무가 완료·정합 상태라는 뜻은 아니다. 조회 기간은 **2026-12-01~2027-01-31**로 잡는다. 원천의 날짜는 한 달 뒤로 옮겼고 월말은 새 월의 월말로 유지했다. 고객 화면에서는 1차 데모 회원으로 로그인해 해당 회원의 쿠폰·포인트·찜 등을 본다.

## 반복 실행과 제약

- 독립 숫자 ID는 원천에 9,180,000,000을 더한 구역을 사용한다. 기준 회원·관리자·코드·창고의 ID는 유지한다. 처리 키와 표시 번호도 별도 구역으로 옮겼다.
- 적립금·예치금 차감 JSON, 가격 승인 근거·매체 증빙·화물 분실의 알려진 JSON 식별자도 새 ID에 맞췄다. 금액·수량은 바꾸지 않았다. 특히 차감 JSON이 원래 구역의 원장을 가리키지 않는지 DB 시험에서 별도로 확인한다.
- 기본 키(PK)가 이미 있으면 건너뛴다. 같은 PK가 `CREATED_BY='C33-018'`이 아닌 다른 자료면 전체를 거절한다. 기존 행의 값은 덮어쓰지 않는다.
- FK·CHECK를 끄거나 INSERT IGNORE로 오류를 숨기지 않는다. 의존 행 순서로 넣고, 상품 현재가·SKU 추가가·상품평 제한의 순환 참조 8곳만 유효한 중간 상태를 거쳐 마지막에 복원한다. 복원은 이번에 새로 넣은 행만 대상으로 한다.
- 전체 DML은 한 트랜잭션이다. 중간에 실패하면 ROLLBACK하고 오류를 다시 알린다. 실행 중인 다른 적재는 이름 있는 DB 잠금으로 거절한다. 임시 실행 프로시저는 정상 실행 뒤 삭제한다.
- 개인정보는 예시의 가짜 이름을 쓰며, 연락처는 기존 가짜 DemoSeed 회원 1의 암호문·검색 해시를 재사용한다. 계좌·주민번호 등 표시용 암호문도 가짜 연락처 암호문을 재사용한 **송금·본인인증 불가 자료**다. 실제 금융 기능에 연결하면 안 된다.
- 새 ID를 넣으므로 AUTO_INCREMENT 값은 올라갈 수 있다. 이 작업은 기존 자료를 지우거나 다음 번호를 되돌리지 않는다.
- 예시 미디어 경로에 해당하는 파일은 이 SQL이 만들지 않는다. 화면의 이미지 대체 표시·별도 예시 이미지 준비는 32번과 확인해야 한다.

## 1번이 돌릴 시험

`FullReviewSeedTest.optInSeedKeepsConstraintsAndIsIdempotent`는 원래 시험 DB와 별개인 임시 DB를 만들고 V 파일·1차 데모를 넣는다. 가짜 연락처를 준비한 뒤 확인값 없는 호출 거절, 919행·179표 적재, 모든 실제 FK, 두 번째 실행의 전체 값 동일, 다른 자료와 PK 충돌 시 무변경을 확인한다. 이 시험이 만든 DB만 마지막에 지운다.

이 세션에서는 시험을 작성하고 javac로 확인했을 뿐 DB·Docker·JUnit·브라우저·외부 업체를 실행하지 않았다. CHECK 전체·쿼리 결과·수신 동의·금액 원장 정합성과 실제 화면 사용성은 DB 시험 및 31번·32번 검수로 확인해야 한다. 기능 스위치는 `s33/jobs/켜는값.md`의 제한을 그대로 따른다.
