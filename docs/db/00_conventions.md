# 00. DB 공통 설계 규칙

> 대상: 자체 브랜드 패션 온라인몰 (2020년 런칭, 연매출 4,700억 원, 국내·해외 생산)
> DB: **MySQL 8.4 LTS** (2026-12-03 Oracle 21c Express Edition에서 전환, DB 전환 결정 전제-1·2, MY-1~MY-14) / Spring Boot + Flyway / **JPA 사용 안 함**
> 기준일: 2026-11-21, DB 전환 반영 2026-12-03, 도메인 통합(접두어 19개 → 10개) 반영 2026-12-06. 사용자가 확정한 공통 결정(선행 결정 1~17번)과 DB 전환 결정(`docs/pdf/결정/DB전환결정/`)을 반영했다. 항목별 선택지와 결정 과정은 `docs/pdf/결정/선행결정/`에 있다.
> 표기: **[확정]** 사용자 결정 / **[후보]** 제안 단계 (각 도메인에서 확정) / **[가정]** 규모 추정

## 1. 규모 가정 [가정]

| 항목 | 가정치 | 산출 근거 | 설계 영향 |
|---|---|---|---|
| 연 주문 수 | 약 470만 건 | 4,700억 원 ÷ 객단가 약 10만 원 | 주문·결제 테이블 파티션 검토 |
| 일 주문 수 | 평균 약 1.3만 건, 최대 약 10만 건 | 블랙프라이데이·시즌오프 기준 | 재고 동시성 제어 |
| 방문·행동 이벤트 | 하루 방문 수십만 회, 이벤트 수백만 행 | 일 주문 수에서 추정 | 행동 로그는 외부 분석 도구 (12-1 C) |
| 누적 주문 (7년) | 약 2,500만 건 | 매출 성장 곡선 반영 | 주문 이력 조회용 인덱스 |
| 누적 회원 | 약 400만 명 (활성 약 150만 명) | | 개인정보 파기·분리 보관 |
| SKU | 누적 약 30만 개 | 스타일당 컬러 3개 × 사이즈 6개 | 재고는 창고 × SKU 단위 |
| 생산 발주 | 연 약 3,000건 | 국내 40%, 해외 60% | 외화, 환율, 통관 관리 |

- (2026-12-03 전까지) 21c XE의 용량 제한(사용자 데이터 12GB 등)으로 테스트 데이터를 줄여 넣기로 했다. MySQL 8.4 Community는 용량 제한이 없다.

## 2. MySQL 문법 기준 [확정, 2026-12-03 DB 전환]

- MySQL 8.4 LTS 기능까지 사용한다 (`JSON`, CHECK 강제, 함수 인덱스, 생성 컬럼, 윈도 함수) (전제-1 A, 선행 결정 2 변경).
- Y/N 값은 `CHAR(1)` + `CHECK (X IN ('Y','N'))`로 처리한다 (`TINYINT(1)`·`BOOLEAN`은 쓰지 않는다, MY-2 A).
- 문자셋은 `utf8mb4`, 기본 정렬은 `utf8mb4_0900_ai_ci`다. 정확히 비교해야 하는 문자 컬럼(분류어 `_CD`, `_NO`, `_URL`, `_IP`, `_VER`, `_YM`이거나 이름에 `IDENTIFIER`·`TOKEN`·`KEY`·`TRANSACTION`·`WAYBILL`이 든 컬럼)은 `utf8mb4_bin`이고, 정의서 타입 칸에 `BIN`으로 표시한다 (MY-5 A, `tools/pdfgen/util/mysql.py`의 `binary_collation`).
- 시간대는 한국 시간 고정: 서버·세션 `time_zone = '+09:00'` (MY-4 A).
- 트랜잭션 격리 수준: 앱 DB 연결의 기본값은 `READ COMMITTED`다(MySQL 기본 `REPEATABLE READ`를 바꿈, binlog 형식 ROW). 일관성은 행 잠금(`FOR UPDATE`)과 조건부 UPDATE로 지키고 일관된 스냅샷에 기대지 않는다. 잠금을 기다리기 전에 잡힌 스냅샷 때문에 먼저 커밋된 변경이 안 보이던 결함을 막으려는 것이다 (구현 IM-787 A, `spring.datasource.hikari.transaction-isolation`). 여러 테이블을 한 시점으로 읽어야 하는 처리가 생기면 그 메서드만 `REPEATABLE READ`로 둔다(IM-788 A, 지금은 없음).
- 테이블 이름 대소문자: `lower_case_table_names = 0`(리눅스), SQL에서도 대문자 이름을 그대로 쓴다 (MY-14 A).
- CHECK는 결과가 UNKNOWN이면 통과한다(Oracle과 같음). NULL 허용 컬럼을 `=`, `⇔`, `IN`으로 비교하는 CHECK는 NULL일 때 막는지 통과시키는지를 문장에 적는다 (예: "(NULL 포함)", "수단이 NULL이면 막는다"). 일괄 `NVL`(MySQL은 `IFNULL`/`COALESCE`)은 쓰지 않는다. 뜻이 바뀌는 CHECK가 있기 때문이다. [확정, 2026-11-26 결제 컬럼 검토 PYC-80 A. 회원·상품·주문 CHECK는 각 도메인을 다시 열 때 점검]
- NULL일 때 막아야 하는 비교는 `컬럼 IS NOT NULL AND 비교`로 쓴다. `… OR 컬럼 >= 값`만 두면 NULL이 UNKNOWN으로 통과한다. [확정, 2026-11-29 재고 컬럼 검토 IC-283 재확인 A]
- MySQL CHECK에 쓸 수 없는 것: `ON DELETE`/`ON UPDATE` 동작(`SET NULL`·`CASCADE`)이 걸린 FK 컬럼, `AUTO_INCREMENT` 컬럼, 비결정 함수(`NOW()`, `CURRENT_TIMESTAMP`), 서브쿼리. CHECK를 유지하고 FK 동작을 빼서 앱이 같은 트랜잭션에서 처리한다. 시각·서브쿼리 조건은 앱 검사다 (MY-9 A).
- 생성 컬럼(`GENERATED ALWAYS AS`)은 기본 `VIRTUAL`, 인덱스·UK·FK·파티션 키에 쓰는 것만 `STORED`. 식은 Oracle 때 것을 그대로 두고 다른 생성 컬럼을 가리키게 바꾸지 않는다 (MY-10 A).
- 부분 UNIQUE: MySQL은 복합 UK에 NULL이 하나라도 있으면 중복으로 보지 않는다. 일반 복합 UK와 효과가 같은 곳은 일반 UK로, 나머지는 함수 인덱스 `UNIQUE ((CASE … END))`로 둔다 (MY-8 A, 테이블별 목록은 도메인별 반영).
- 파티션: InnoDB 파티션 테이블은 FK를 걸 수도 받을 수도 없고, 모든 PK·UK에 파티션 키가 들어가야 한다(GLOBAL 인덱스·참조 파티션 없음). 다른 테이블이 가리키는 거래 테이블은 파티션 없이 FK를 유지하고, 아무도 가리키지 않는 로그·이력만 파티션을 둔다(그 FK는 인덱스 + 앱 검사 + 매일 검증 배치) (MY-7 A, 테이블별 분류는 도메인별 질문).
- 저장 암호화: InnoDB 저장 암호화(테이블스페이스·redo·undo·binlog, keyring 컴포넌트)를 모든 테이블에 쓴다. Oracle TDE 자리다 (MY-11 A).
- `COMMENT`: 컬럼 1,024자, 테이블 2,048자 한도. 넘으면 설명을 첫 문장 + "(정의서 참조)"로 줄인다 (MY-13 A).
- 스키마 이름은 미확정이다.

## 3. 네이밍 규칙 [확정]

| 대상 | 규칙 | 예시 |
|---|---|---|
| 대소문자 | 따옴표 없는 대문자 snake_case | `MBR_MEMBER` |
| 테이블 | `{접두어}_{엔티티}`, 단수형, `TB_` 없음 | `ORD_ORDER_ITEM` |
| PK 컬럼 | `{엔티티}_ID`, FK도 같은 이름 | `ORDER_ID` |
| 업무 키 | `_NO` | `ORDER_NO` |
| 컬럼 | 본체는 풀 영단어 + 약어 분류어 | `MEMBER_NM`, `ORDER_STATUS_CD` |
| 이름 길이 | 64자 이내 (MySQL 식별자 한도, MY-6 A). 넘는 제약·인덱스 이름은 아래 약어 사전으로 컬럼 부분만 줄인다 | |
| PK | `PK_{T}` | `PK_MBR_MEMBER` |
| FK | `FK_{T}_{FK컬럼}` | `FK_ORD_ORDER_MEMBER_ID` |
| UK | `UK_{T}_{컬럼}` | `UK_MBR_MEMBER_LOGIN_ID` |
| 인덱스 | `IX_{T}_{컬럼}` | `IX_ORD_ORDER_MEMBER_ID_ORDERED_AT` |
| CHECK | `CK_{T}_{컬럼}` | `CK_MBR_MEMBER_STATUS_CD` |

### 64자를 넘는 이름의 약어 사전 (MY-6 A)

64자를 넘는 제약·인덱스 이름만 컬럼 부분의 단어를 아래처럼 줄인다. 테이블 부분은 줄이지 않는다. 단어 약어로도 넘으면 구 약어를 먼저 쓴다. 그래도 넘으면 사전에 더한다 (`tools/pdfgen/util/mysql.py`의 `ABBR`, `ABBR_PHRASE`, `short_name`). 2026-12-03 기준 11개를 줄였고(2026-12-04 주문 OC-293 A로 상태 이력 UK·IX·복합 FK 3개를 더 줄임), 정의서 인덱스·제약 행에 원래 이름을 괄호로 남겼다.

| 단어 | 약어 | 단어 | 약어 | 단어 | 약어 |
|---|---|---|---|---|---|
| `IDENTIFIER` | `IDNT` | `AUTHENTICATION` | `AUTH` | `EXTERNAL` | `EXT` |
| `ACCOUNT` | `ACCT` | `MEMBER` | `MBR` | `PREFERENCE` | `PREF` |
| `DIMENSION` | `DIM` | `CATEGORY` | `CAT` | `SOURCE` | `SRC` |
| `TARGET` | `TGT` | `DISCOUNT` | `DSCNT` | `ATTEMPTED` | `ATMPT` |
| `PREFIX` | `PFX` | `DEVICE` | `DVC` | `MOBILE` | `MOB` |
| `PHONE` | `PHN` | `DIGITS` | `DGT` | `LARGE` | `LRG` |
| `MIDDLE` | `MID` | `SMALL` | `SML` | `SESSION` | `SESS` |
| `VENDOR` | `VND` | `SEGMENT` | `SEG` | `PRICE` | `PRC` |
| `CHANGE` | `CHG` | `REQUEST` | `REQ` | `STYLE` | `STY` |
| `COLOR` | `CLR` | `START` | `STRT` | `APPLY` | `APLY` |
| `TYPE` | `TP` | `YEAR` | `YR` | `LOGIN` | `LGN` |
| `NAME` | `NM` | `LAST` | `LST` | `FOUR` | `4` |
| `NORMALIZED` | `NORM` | `FUNCTION` | `FUNC` | `PROCESSED` | `PROC` |

(`NORMALIZED`·`FUNCTION`은 2026-12-05 시스템 SY-1~SY-32 인덱스 때, `PROCESSED`는 2026-12-06 도메인 통합 DG-4 A로 관리자 테이블 이름이 길어졌을 때 더함.)

| 구 (여러 단어 컬럼 이름) | 약어 |
|---|---|
| `PRICE_CHANGE_REQUEST_ID` | `PCR_ID` |
| `STYLE_COLOR_ID` | `SC_ID` |
| `PRICE_ROW_TYPE_CD` | `PRT_CD` |
| `APPLY_START_AT` | `APL_ST_AT` |
| `ORDER_ITEM_STATUS_HIST_ID` | `OISH_ID` (주문 OC-293 A, 2026-12-04) |
| `AUTO_CONFIRM_BASIS_STATUS_HIST_ID` | `ACB_SH_ID` (주문 OC-293 A, 2026-12-04) |
| `OUT_OF_STOCK_PROCESS_KEY_VAL` | `OOS_PROCESS_KEY_VAL` (결제 PYC-157 A, 2026-12-04) |
| `MANUAL_CHECK_RESOLVER_ADMIN_USER_ID` | `MCR_ADMIN_USER_ID` (결제 PYC-215 A, 2026-12-12) |
| `DISPLAY_CONTENT_TYPE_CD` | `DCT_CD` (상품 PC-197 A, 2026-12-04) |
| `CONTENT_VERSION_NO` | `CV_NO` (상품 PC-197 A, 2026-12-04) |
| `DISPLAY_END_AT` | `DE_AT` (상품 PC-197 A, 2026-12-04) |
| `ORIGINAL_ADJUSTMENT_LEDGER_ID` | `OAL_ID` (정산 WC-16 A, 2026-12-12) |
| `RECONCILIATION_DIFFERENCE_ID` | `RDF_ID` (정산 WC-16 A, 2026-12-12) |
| `HANDLER_ADMIN_USER_ID` | `HAU_ID` (정산 WC-16 A, 2026-12-12) |
| `DIFFERENCE_RESOLUTION_CD` | `DRS_CD` (정산 WC-16 A, 2026-12-12) |
| `SUBJECT_TYPE_CD` | `ST_CD` (시스템 SY-79 A, 2026-12-17) |
| `SUBJECT_REF_VAL` | `SR_VAL` (시스템 SY-79 A, 2026-12-17) |
| `VERIFICATION_PURPOSE_CD` | `VP_CD` (시스템 SY-17 A, 2026-12-05) |
| `VERIFICATION_TARGET_TYPE_CD` | `VTT_CD` (시스템 SY-17 A, 2026-12-05) |

### 도메인 접두어 (10개) [확정]

2026-12-06 도메인 통합(DG-1 C~DG-8 A, `docs/pdf/결정/도메인통합결정/`)으로 19개를 10개로 줄였다. 회원·상품·주문·결제·재고·배송 6개 도메인은 그대로이고, 나머지 13개 도메인은 묶음 4개로 합쳐 묶음 접두어 하나를 쓴다(DG-2 A, DG-3 A).

| 접두어 | 도메인·묶음 | 묶음에 든 도메인 (옛 접두어) |
|---|---|---|
| `MBR` | 회원 | |
| `PRD` | 상품 | |
| `ORD` | 주문 (장바구니 포함) | |
| `PAY` | 결제 | |
| `INV` | 재고 수량·원장 | |
| `DLV` | 배송 | |
| `SYS` | 운영 기반 묶음 | 공통코드(`CMM`), 관리자(`ADM`), 시스템(`SYS`: 이력, 분리 보관, 예약, 외부 업체, 검색어 로그, 앱 버전), 배치(`BAT`), 알림(`NTF`) |
| `PRM` | 마케팅·전시 묶음 | 전시(`DSP`), 프로모션(`PRM`), 리뷰(`RVW`) |
| `CLM` | 고객 지원 묶음 | 클레임(`CLM`), 고객센터(`CS`) |
| `SCM` | 공급·정산 묶음 | 창고·입출고 작업(`WMS`), 생산·소싱(`SCM`), 정산(`STL`) |

- 옛 접두어의 뜻은 테이블 이름 본체 앞 단어로 남긴다 (DG-4 A): `ADM_` → `SYS_ADMIN_`, `BAT_` → `SYS_BATCH_`, `NTF_` → `SYS_NOTIFICATION_`, `CMM_` → `SYS_`, `WMS_` → `SCM_`. 예: `SYS_ADMIN_USER`, `SYS_CODE`, `SYS_BATCH_JOB`, `SYS_NOTIFICATION_SEND`, `SCM_WAREHOUSE`.
- 공통코드 그룹 소유 도메인(`OWNER_DOMAIN_CD`) 값도 이 10개이고, 두 도메인 이상이 쓰는 그룹은 `SYS`다 (DG-7 C).
- 창고 관리 시스템을 뜻하는 "WMS"(요청 키 접두어 `WMS_COUNT:`, 컬럼 `WMS_INBOUND_ORDER_ID`)는 도메인 접두어가 아니라 그대로다.

### 분류어 (23개)

| 분류어 | 의미 | 타입 |
|---|---|---|
| `_ID` | 대리 키 | `BIGINT` (PK는 `AUTO_INCREMENT`) |
| `_NO` | 업무 번호 | `VARCHAR` (`utf8mb4_bin`) |
| `_CD` | 코드 | `VARCHAR` (`utf8mb4_bin`) |
| `_NM` | 이름 | `VARCHAR` |
| `_YN` | 여부 | `CHAR(1)` + CHECK |
| `_AMT` | 원화 금액 | `DECIMAL(15,0)` |
| `_QTY` | 수량 | `INT` (10자리 이상 `BIGINT`) |
| `_CNT` | 횟수·건수 | `INT` |
| `_RT` | 비율 | `DECIMAL(5,2)` 등 |
| `_AT` | 시각 | `DATETIME(6)` (KST) |
| `_DT` | 일자 (시각 부분 0) | `DATE` |
| `_CN` | 긴 내용 | `VARCHAR` / `LONGTEXT` (1,000 이상인 긴 글은 `TEXT` 여부를 도메인별로, MY-3 B) |
| `_URL` | 주소 | `VARCHAR` (`utf8mb4_bin`) |
| `_ENC` | 암호문 | `VARBINARY(n)`. 예외: 소셜 응답 원문은 `LONGBLOB` (C-49, MY-2 A) |
| `_HASH` | 해시 값 | 검색용 HMAC·토큰 해시는 `BINARY(32)`, 비밀번호·PIN용 Argon2id는 `VARCHAR(255)` (솔트·파라미터 포함 문자열, C-70) |
| `_SN` | 순번·정렬 순서 | `INT` |
| `_VAL` | 단위가 있는 수치 | `INT` / `DECIMAL` |
| `_VER` | 버전 | `VARCHAR` (`utf8mb4_bin`) |
| `_YM` | 연월 | `VARCHAR(6)` |
| `_JSON` | JSON 값 | `JSON` |
| `_IP` | IP 주소 | `VARCHAR` (`utf8mb4_bin`) |
| `_DESC` | 짧은 설명 | `VARCHAR` |
| `_ADDR` | 주소 (평문 도로명·지번 주소) | `VARCHAR` (2026-11-23 컬럼 검토 C-76 추가) |

- 영문 `WITHDRAW`는 1차 이름에서 세 뜻으로 쓰인다: 회원 탈퇴(`MBR_MEMBER.WITHDRAWN_AT`, 회원 상태 `WITHDRAWN`), 반영 전 철회(가격 이력·가격 변경 요청의 `WITHDRAWN_AT`), 청약철회(`WITHDRAWAL_RESTRICTION_CD`, `CUSTOMER_WITHDRAWAL_*`). 1차 물리명은 그대로 두고, 2차 이후 새 칸은 철회를 `REVOKE`, 청약철회를 `CONSUMER_WITHDRAWAL`로 짓는다(회원 탈퇴만 `WITHDRAW`, 2026-12-19 회원 C-307 A).
- 같은 뜻은 한 이름으로 쓴다 (2026-12-19 1차 8건을 맞춤, 상품 PC-362 A 경위): 관리자 FK는 관리자 PK와 같은 `…_ADMIN_USER_ID`, 취소·반품 수량은 `CANCELED_QTY`·`RETURNED_QTY`, 적용 기간은 `APPLY_START_AT`·`APPLY_END_AT`, 상태 변경 사유는 `STATUS_CHANGE_REASON_CD`, 이력의 원인 칸은 `SOURCE_` 접두, 가입 채널은 `JOIN_CHANNEL_CD`, 처리 일시·관리자는 `PROCESSED_*`.
- `VARCHAR(n)`의 n은 글자 수다(Oracle `VARCHAR2(n)`은 바이트). 2026-12-03 변환에서는 숫자를 그대로 옮겼고, 한글이 들어가는 컬럼은 바이트 수 ÷ 3(올림)으로 줄인다(MY-3 B, 한글 컬럼 목록 확인 뒤 반영).

## 4. 키 전략 [확정]

- PK는 `BIGINT AUTO_INCREMENT`다 (MY-1 A, 선행 결정 1 변경). 시퀀스·CACHE 규칙은 없다.
- PK·FK 타입은 `BIGINT`(부호 있음)다 (MY-2 A).
- 매핑 테이블: 단순 연결은 복합 PK, 참조되거나 이력·상태·차수가 있으면 대리 PK + 복합 UK.
- 대리 PK가 기본이고, 업무상 식별 가치가 있는 테이블에만 업무 키 UNIQUE를 둔다. 업무 키 형식·발번 방식은 각 도메인에서 정한다.
- 외부 분석 도구에는 `MEMBER_ID` 대신 회원 테이블의 분석용 무작위 식별자를 보낸다 (12-4).

## 5. 시스템 컬럼 [확정]

모든 테이블 끝에 둔다. 로그·원장 테이블도 포함한다.

| 컬럼 | 타입 | 설명 |
|---|---|---|
| `CREATED_BY_TYPE_CD` | `VARCHAR(20)` | 생성 행위자 유형 |
| `CREATED_BY` | `VARCHAR(100)` | 생성 행위자 식별자 |
| `CREATED_AT` | `DATETIME(6)` 기본값 `CURRENT_TIMESTAMP(6)` | 생성 시각 |
| `UPDATED_BY_TYPE_CD` | `VARCHAR(20)` | 수정 행위자 유형 |
| `UPDATED_BY` | `VARCHAR(100)` | 수정 행위자 식별자 |
| `UPDATED_AT` | `DATETIME(6)` | 수정 시각 |

- 논리 삭제 테이블은 `DELETED_BY_TYPE_CD`, `DELETED_BY`, `DELETED_AT`을 추가한다.
- 행위자 유형: `MEMBER`, `ADMIN`, `SYSTEM`, `BATCH`, `EXTERNAL`, `GUEST`. 모든 테이블에 유형 CHECK를 건다.
- 식별자: 회원·관리자 ID, 처리 이름, 배치 작업명, 업체 코드(`EXTERNAL`), 비회원 주문번호(`GUEST`).
- 회원 가입은 INSERT 직후 같은 트랜잭션에서 `CREATED_BY`·`UPDATED_BY`를 `LAST_INSERT_ID()`(새 `MEMBER_ID`)로 채운다 (MY-1 A). 관리자 대리 작업은 실제 작업자를 기록한다.
- 값은 애플리케이션 공통 코드가 채운다. DB 이벤트 배치(Event Scheduler)는 저장 프로시저에서 직접 채운다 (MY-12 A).

## 6. 삭제·이력 정책 [확정]

| 테이블 유형 | 처리 |
|---|---|
| 거래·원장·이력 | 삭제·수정하지 않는다. 반대 금액 행으로 정정한다. |
| 로그 | 보관 기간이 지나면 파티션 단위로 제거한다 (파티션을 유지하는 로그·이력만, MY-7 A). |
| 상태가 있는 엔티티 (회원, 상품, 발주, 관리자) | 상태 코드로 처리한다. |
| 마스터·설정 | 논리 삭제 (`DELETED_*`). `USE_YN`(사용 중지)과 별도. |
| 회원 소유 목록·단순 매핑 (장바구니, 위시리스트, 배송지) | 물리 삭제한다. |

- 조회할 때 `DELETED_AT IS NULL`을 직접 쓴다. 공통 조회 조건과 삭제 행 자동 테스트로 누락을 막는다.
- 개인정보 없는 논리 삭제 행은 1년 뒤 물리 삭제한다. 재사용 금지 값은 지우기 전에 `SYS_RESERVED_KEY`로 옮긴다.
- 자식이 있는 부모는 삭제할 수 없고 `USE_YN`으로 사용 중지만 한다.
- UNIQUE: 재사용 금지 값(주문번호, 업무 코드 등)은 일반 UK. 이메일·휴대폰은 탈퇴 확정 시 HMAC 해시를 NULL로 바꾸고 일반 UNIQUE를 유지한다.
- 상태 이력: 대량 도메인(주문·클레임 후보)은 전용 이력 테이블, 나머지는 `SYS_STATUS_HIST`.
- 범용 테이블(`SYS_STATUS_HIST`, `SYS_PII_ARCHIVE`)은 대상별 FK 컬럼 + 정확히 하나만 채우는 CHECK로 참조한다.

## 7. 금액·통화 [확정]

- 원화 `_AMT`는 `DECIMAL(15,0)`이다 (MY-2 A).
- 외화(생산·소싱만)는 `DECIMAL(18,4)`에 통화 코드와 환율 컬럼을 함께 둔다.
- 할인 배분은 주문 상품 × 할인 출처 배분 테이블에 둔다 (15-5 B). 끝수 처리 규칙은 주문 도메인에서 정한다.
  - 2026-12-01 주문 컬럼 검토 OC-152 A로 변경: 배분 테이블 대신 주문 상품의 출처별 컬럼(상품 쿠폰, 장바구니 쿠폰, 프로모션, 결제 수단 행사, 등급, 임직원, 적립금 구매·기타, 예치금)에 둔다. 출처마다 주문 상품당 최대 1개다 (OC-153 A). 끝수는 금액이 가장 큰 행에 더한다 (주문 6-5 A).

## 8. 코드값 관리 [확정]

- 정해진 값 중 하나를 고르는 컬럼은 값 목록(코드, 한글명, 영문명, 설명, 정렬)을 정의한다.
- 값은 `SYS_CODE_GROUP` / `SYS_CODE`(`ATTR1`~`ATTR5`)나 마스터 테이블에 담는다.
- 상태처럼 로직이 걸린 코드는 CHECK 제약도 건다.
- 예외적으로 외부 업체는 마스터 테이블에 둔다 (13-6, 규칙 5 예외). 업체 종류는 `SYS_CODE`.

## 9. 개인정보 보호 [확정]

| 항목 | 방식 |
|---|---|
| 암호화 대상 | 법정 필수 항목(고유식별정보, 생체정보, 계좌번호, 카드 관련 값, 인증정보) + 휴대폰, 이메일, 상세 주소. 비밀번호는 일방향 해시. 이름, 생년월일, 도로명·지번 주소는 평문 + 저장 암호화 (2026-11-23 컬럼 검토 C-72·C-73, 모든 도메인). 체형은 대상 아님 |
| 암호화 | 애플리케이션 AES-256-GCM + KMS 봉투 암호화, InnoDB 저장 암호화 병행 (Oracle 때는 TDE, MY-11 A) |
| 저장 형식 | `_ENC` `VARBINARY(n)` (키 버전 1 + IV 12 + 태그 16 + 데이터 = 평문 + 29바이트). 예외: Oracle `RAW` 한도(2000바이트)를 넘을 수 있어 `BLOB`으로 두었던 값은 `LONGBLOB`에 같은 구성으로 저장한다. 현재 대상은 소셜 제공자 사용자 정보 응답 원문 `MBR_LOGIN_ACCOUNT.PROVIDER_PROFILE_JSON_ENC` 1개 (2026-11-23 컬럼 검토 C-49) |
| 검색용 해시 | HMAC-SHA256 + 정규화, `_HASH` `BINARY(32)` |
| 비밀번호 | Argon2id (회원, 관리자, 비회원 주문 비밀번호, 결제 PIN). 결과는 `_HASH` `VARCHAR(255)` (2026-11-23 컬럼 검토 C-70) |
| 마스킹 | 애플리케이션에서. 외부에서 받은 마스킹 값만 그대로 저장 |
| 분리 보관 | `SYS_PII_ARCHIVE` |
| 감사 로그 | 용도별 분리 (개인정보 접속 기록, 관리자 작업, 데이터 변경). 원문 대신 마스킹 값 |

### 개인정보 보유·파기

- 행 단위 파기 테이블에 공통 컬럼 4개를 둔다: `PII_RETENTION_REASON_CD`, `PII_RETENTION_BASE_DT`(이름 후보), `PII_RETENTION_END_DT`, `PII_PURGED_AT`.
- 보유 기간은 `SYS_CODE`에 두고, 법정 보유 코드는 도메인마다 추가한다.
- 파기는 NULL 처리가 기본이다. 파기 대상 컬럼은 NULL 허용, 필수 여부는 애플리케이션에서 검증한다.
- 파기 실행: 이벤트 즉시 + 일 배치(파기 예정일 경과분).
- 백업 보관 기간: 30일.

## 10. 배치·대량 삭제 [확정]

- MySQL Event Scheduler + 저장 프로시저: 파기, 만료 행 정리, 파티션 제거, 집계 (MY-12 A, Oracle 때는 스케줄러 + PL/SQL).
- 애플리케이션 배치: 복호화가 필요한 알림 발송, 외부 대사(택배사, PG).
- 실행 이력 테이블과 애플리케이션 배치용 잠금 테이블을 둔다 (옛 `BAT`, 지금은 운영 기반 묶음 `SYS_BATCH_JOB`·`SYS_BATCH_RUN`).
- 대량 삭제: 파티션을 유지하는 시간순 만료 로그·이력은 파티션 제거, 그 밖(파티션 없는 거래 테이블, 행별 기한 테이블)은 나눠서 DELETE (MY-7 A).
- Redis는 쓰지 않는다. 토큰, 인증번호, 로그인 실패 횟수, 최근 본 상품, 중복 요청 키는 DB에 둔다.

## 11. 파티셔닝·인덱스 [후보]

아래는 제안 단계이며 각 도메인에서 확정한다.

- 파티션은 아무도 FK로 가리키지 않는 로그·이력 테이블에만 둔다(MY-7 A). MySQL에는 `INTERVAL` 파티션이 없어 월·일 `RANGE` 파티션을 배치가 미리 더한다.
  - 회원 적용 (2026-12-03): 파티션 테이블 PK는 (대리 ID `AUTO_INCREMENT`, 파티션 키) 복합 PK (C-236 A). 새 달 파티션은 Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 것을 더하고 끝에 `MAXVALUE` 안전 파티션을 둔다 (C-237 A). 참조받지 않아도 건수가 적고 FK가 중요한 이력은 파티션 없이 FK를 지킬 수 있다 (회원 등급 변경 이력, C-235 B). 다른 도메인은 그 도메인 질문에서 정한다.
  - 배송 적용 (2026-12-03): 상태 이력(출고·회수)은 파티션 없이 FK 유지 (DC-99 B). 추적 이벤트(출고·회수)는 중복 수신 방지 UK에 파티션 키가 들어가도록 파티션 키를 이벤트 발생 일시로 바꾸고 운송장 FK를 뺀다 (DC-100 A), UK는 `COALESCE` 함수 UK (DC-101 A). 파티션 테이블 3개의 PK와 파티션 생성은 회원과 같다 (DC-102 A).
  - 상품 적용 (2026-12-03): 표시 내용 이력(PC-114 B)과 일별 판매 집계(PC-115 B)는 파티션 없이 FK 유지. 파티션은 검색 색인 아웃박스 하나이고 PK와 파티션 생성은 회원과 같다 (PC-116 A). 관리 분류·가격 이력 UK는 NULL 칸을 `COALESCE`로 바꾼 함수 UK (PC-112 A, PC-113 A).
  - 주문 적용 (2026-12-03): 주문 계열 9개 테이블(주문, 주문 상세, 회원·비회원 주문 상세, 주문 부가 정보, 주문 상품, 주문 상품 상세, 상태 이력, 주문 처리 기록)은 참조 파티션이 없어 파티션 없이 FK 유지, 10년이 지난 주문은 매달 배치가 자식부터 나눠 DELETE (OC-254 A). 파티션은 비회원 조회 시도 로그 하나이고 PK와 파티션 생성은 회원과 같다 (OC-255 A). 두 키 중 하나만 값이 있는 장바구니 UK는 일반 UK 2개로 나눈다 (OC-251 A). CHECK·생성 컬럼은 `AUTO_INCREMENT` 컬럼을 쓸 수 없어, 자기 행 번호를 쓰던 생성 컬럼은 일반 컬럼 + 애플리케이션이 `LAST_INSERT_ID()`로 채움 + 매일 검증(OC-252 A), 자기 참조 금지 CHECK는 매일 검증 배치로 (OC-253 A).
  - 결제 적용 (2026-12-03): 결제 거래 10개 테이블(결제, 결제 수단 상세, 결제 부가 정보, 결제 처리 정보, 환불 요청, 결제 취소, 결제 취소 상세, 현금영수증, 세금계산서, 차지백)은 파티션 없이 FK 유지, 행은 주문 10년 삭제 배치와 결제 만료 주문 삭제가 자식부터 지운다 (PYC-151 A). 웹훅 수신함은 모든 기간 중복 방지 UK를 지키려고 파티션 없이 매일 나눠 DELETE (PYC-152 A). 파티션은 PG 호출 요약 로그(PK (ID, 요청 일시))와 PG 성능 5분 집계 둘 (PYC-153 A). NULL이 든 복합 UK는 `COALESCE(PG_CD, '')` 함수 UK (PYC-149 A). 이름 잠금은 `GET_LOCK` + 커밋·롤백 뒤 `RELEASE_LOCK`, 이름 64자를 넘으면 접두어 + SHA-256 앞 40자 (PYC-155 A).
  - 재고 적용 (2026-12-03): 수불 원장 3개(판매 상품, 사은품, 운영자재), 안전 재고 변경 이력, 출고용 재고 확보, 확보 해제·전환 이력은 파티션 없이 FK와 UK(중복 방지 키, 정정 대상, 진행 중 확보 1행 등)를 지키고 기한이 지난 행을 매일 나눠 DELETE (IC-400 A~IC-403 A). 파티션은 재고 스냅샷 하나(스냅샷 일자 월 `RANGE COLUMNS`, PK (ID, 스냅샷 일자), 현재고 FK 없음, IC-404 A·IC-405 A). 대상 ID 하나만 채우는 복합 UK는 일반 UK (IC-399 A). `UPDATE … RETURNING`은 UPDATE 직후 같은 트랜잭션 재조회 (IC-406 A). 테이블 잠금 모드 대신 행 잠금(`FOR SHARE` / 모든 행 연월 순서 `FOR UPDATE`) (IC-407 A).
  - 자기 행 참조 금지 CHECK (2026-12-04): MySQL CHECK는 `AUTO_INCREMENT` 컬럼을 쓸 수 없어 `원래 ID <> 자기 ID` 같은 CHECK를 두지 않고, 애플리케이션이 넣고 고칠 때 검사 + 매일 검증 배치로 막는다 (주문 OC-253 A, 상품 PC-118 A, 배송은 같은 답 A로 반영 대기). 정의서를 만들 때 `util/mysql.py`의 `check_tables()`가 이런 CHECK를 경고로 찾는다.
  - 확정된 것: 검색어 로그 일 단위 파티션(12-2), 알림 발송 이력 월 단위 파티션(13-4).
- 모든 FK 컬럼에 인덱스를 만든다. InnoDB는 FK 컬럼에 인덱스가 없으면 자동으로 만든다. 정의서에는 이름을 붙여 적는다.
- 복합 인덱스는 동등 조건 → 범위 조건 순서로 만든다.

## 12. 마이그레이션

- DDL은 Flyway로 관리한다. 파일 경로와 버전 규칙은 미확정이다.
- 데이터 접근 기술(JPA 외)은 DB 설계 범위 밖이며 백엔드 개발 때 정한다.

## 13. 용어 [확정]

설계 문서에 나오는 약어와 용어의 뜻은 `docs/pdf/용어집/DB용어집.pdf`에 정리했다. 그룹과 용어는 아래와 같다.

| 그룹 | 용어 |
|---|---|
| 키와 제약조건 | PK(기본 키), FK(외래 키), UK(고유 키), CK(체크 제약), 복합 PK, 대리 PK, 업무 키 |
| 인덱스 | IX(인덱스), 함수 기반 UNIQUE 인덱스, LOCAL 인덱스 |
| 채번과 저장 구조 | `AUTO_INCREMENT`, 파티션 (Oracle 때: 시퀀스, CACHE, INTERVAL 파티션) |
| 삭제와 보존 | 논리 삭제, 물리 삭제, 사용 중지(`USE_YN`), 비식별화, 파기 |
| 개인정보 | 암호문(`_ENC`), 검색 해시(`_HASH`), 마스킹 |
| 설계 패턴 | 스냅샷, 캐시 컬럼, 원장, 이력(`_HIST`), 로그(`_LOG`) |
| 주문 도메인 추가 (2026-11-25) | GLOBAL 인덱스(Oracle 전용, MySQL에는 없음), 함수 기반 인덱스(MySQL 함수 인덱스), 가상 컬럼(MySQL 생성 컬럼), 파티션 제거 |
