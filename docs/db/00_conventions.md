# 00. DB 공통 설계 규칙

> 대상: 자체 브랜드 패션 온라인몰 (2020년 런칭, 연매출 4,700억 원, 국내·해외 생산)
> DB: **MySQL 8.4 LTS** (2026-12-03 Oracle 21c Express Edition에서 전환, DB 전환 결정 전제-1·2, MY-1~MY-14) / Spring Boot + Flyway / **JPA 사용 안 함**
> 기준일: 2026-11-21, DB 전환 반영 2026-12-03, 도메인 통합(접두어 19개 → 10개) 반영 2026-12-06, 공통 명명 정책(NS-1~NS-26) 반영 2026-12-20. 사용자가 확정한 공통 결정(선행 결정 1~17번)과 DB 전환 결정(`docs/pdf/결정/DB전환결정/`)을 반영했다. 항목별 선택지와 결정 과정은 `docs/pdf/결정/선행결정/`에 있다.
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

> 2026-12-20 공통 명명 정책(NS-1~NS-26)을 반영했다. 질문 원문과 기존 결정과의 관계는 `docs/pdf/결정/명명규칙결정/명명규칙_결정기록.pdf`에 있다. 도메인별로 확정한 이름은 같은 문서 5장에 적는다 (NS-28 회원 1차 10개, NS-30 상품 1차 16개의 테이블명, NS-31 거기에 딸린 PK 3개·참조 컬럼 5개, NS-33 결제 1차 10개의 테이블명, NS-34 거기에 딸린 PK 1개·참조 컬럼 7개, NS-36 주문 1차 7개 유지, NS-37 재고 1차 8개 유지, NS-38 배송 1차 6개의 테이블명, NS-39 거기에 딸린 PK 2개·참조 컬럼 17개, NS-43 운영 기반 1차 27개의 테이블명, NS-44 거기에 딸린 PK 2개, NS-46 공급·정산 1차 2개의 테이블명, NS-47 거기에 딸린 PK 1개·참조 컬럼 15개. 이것으로 1차 테이블 86개의 이름을 모두 확정했고(유지 74개, 변경 12개), 변경 전·후 목록은 그 문서 7장에 있다. 컬럼명은 8장에 도메인별로 적는다: NS-50 회원 1차 컬럼 247개(유지 205개, 변경 42개), NS-51 회원 `WITHDRAWAL_TYPE_CD`의 논리명 "탈퇴 유형 코드", NS-52 회원 1차 논리명 95개, NS-53 상품 1차 컬럼 595개(유지 516개, 변경 79개), NS-57 상품 1차 논리명 개선안 232개(검토 원문), NS-110 상품 1차 논리명 확정 227개, NS-111 전 도메인 캐시 논리명, NS-61 주문 1차 컬럼 301개(유지 263개, 변경 38개), NS-62 주문 1차 논리명 113개, NS-66 결제 1차 컬럼 366개(유지 305개, 변경 61개), NS-67 결제 1차 논리명 120개. 컬럼명을 검토하며 함께 정한 설계 결정(NS-63~NS-65, NS-70~NS-72)은 9장에 있다. 바꾸기로 한 이름은 2026-12-21에 설계 원본, DDL, 서버, 화면에 모두 반영했다. 근거는 `docs/db/naming/최종검증_2026-12-21.md`).
> **이 정책은 이름을 짓는 기준이고, 개별 테이블명·컬럼명의 변경을 승인한 것은 아니다.** 새 이름은 이 기준으로 짓는다. 기준에 맞지 않는 기존 이름은 도메인별로 변경을 정할 때까지 그대로 쓴다. 1차 이름은 그 뒤 NS-27~NS-115로 도메인별로 정해 2026-12-21에 반영했고, 지금 이 문장은 2차 이후 이름에 해당한다.

| 대상 | 규칙 | 예시 |
|---|---|---|
| 대소문자 | 따옴표 없는 대문자 snake_case | `MBR_MEMBER` |
| 테이블 | `{접두어}_{엔티티}`, 단수형, `TB_` 없음 | `ORD_ORDER_ITEM` |
| PK 컬럼 | `{엔티티}_ID`, FK도 같은 이름. `SYS_ADMIN_*` 테이블의 PK에도 `ADMIN_`을 넣는다 (NS-19) | `ORDER_ID`, `ADMIN_USER_ID` |
| 업무 키 | `_NO` | `ORDER_NO` |
| 컬럼 | 본체는 풀 영단어 + 약어 분류어 | `MEMBER_NM`, `ORDER_STATUS_CD` |
| 이름 길이 | 64자 이내 (MySQL 식별자 한도, MY-6 A). 넘는 제약·인덱스 이름은 아래 약어 사전으로 컬럼 부분만 줄인다 | |
| PK | `PK_{T}` | `PK_MBR_MEMBER` |
| FK | `FK_{T}_{FK컬럼}` | `FK_ORD_ORDER_MEMBER_ID` |
| UK | `UK_{T}_{컬럼}` | `UK_MBR_MEMBER_LOGIN_ID` |
| 인덱스 | `IX_{T}_{컬럼}` | `IX_ORD_ORDER_MEMBER_ID_ORDERED_AT` |
| CHECK | `CK_{T}_{컬럼}` | `CK_MBR_MEMBER_STATUS_CD` |

### 64자를 넘는 이름의 약어 사전 (MY-6 A)

64자를 넘는 제약·인덱스 이름만 컬럼 부분의 단어를 아래처럼 줄인다. 이 약어는 테이블·컬럼 이름에 쓰지 않는다 (NS-8). 테이블 부분은 줄이지 않는다. 단어 약어로도 넘으면 구 약어를 먼저 쓴다. 그래도 넘으면 사전에 더한다 (`tools/pdfgen/util/mysql.py`의 `ABBR`, `ABBR_PHRASE`, `short_name`). 2026-12-03 기준 11개를 줄였고(2026-12-04 주문 OC-293 A로 상태 이력 UK·IX·복합 FK 3개를 더 줄임), 정의서 인덱스·제약 행에 원래 이름을 괄호로 남겼다.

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
| `AUTO_CONFIRM_BASIS_STATUS_HIST_ID` | `ACB_SH_ID` (주문 OC-293 A, 2026-12-04. 컬럼 이름이 `AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID`로 바뀌면 `ACB_OISH_ID`(NS-60)) |
| `OUT_OF_STOCK_PROCESS_KEY_VAL` | `OOS_PROCESS_KEY_VAL` (결제 PYC-157 A, 2026-12-04) |
| `MANUAL_CHECK_RESOLVER_ADMIN_USER_ID` | `MCR_ADMIN_USER_ID` (결제 PYC-215 A, 2026-12-12). 2차 예치금 출금 요청이 쓴다 |
| `MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID` | `MCR_ADMIN_USER_ID` (NS-69, 2026-12-20. 2026-12-21부터 씀. 위 옛 이름도 2차 표가 쓰므로 함께 둔다) |
| `SOURCE_SHIPMENT_REQUEST_ITEM_ID` | `SOURCE_SRI_ID` (NS-69, 2026-12-20. 2026-12-21부터 씀) |
| `DISPLAY_CONTENT_TYPE_CD` | `DCT` (NS-31, 2026-12-20. 전에는 `DCT_CD`, 상품 PC-197 A. 2026-12-21에 컬럼 이름이 `STYLE_DISPLAY_CONTENT_TYPE_CD`로 바뀌어 지금 제약 이름은 `SDCT`다(NS-56)) |
| `STYLE_DISPLAY_CONTENT_HIST_ID` | `SDCH_ID` (NS-31, 2026-12-20. 2026-12-21부터 씀) |
| `CONTENT_VERSION_NO` | `CV_NO` (상품 PC-197 A, 2026-12-04) |
| `DISPLAY_END_AT` | `DE_AT` (상품 PC-197 A, 2026-12-04) |
| `ORIGINAL_ADJUSTMENT_LEDGER_ID` | `OAL_ID` (정산 WC-16 A, 2026-12-12) |
| `RECONCILIATION_DIFFERENCE_ID` | `RDF_ID` (정산 WC-16 A, 2026-12-12) |
| `HANDLER_ADMIN_USER_ID` | `HAU_ID` (정산 WC-16 A, 2026-12-12) |
| `DIFFERENCE_RESOLUTION_CD` | `DRS_CD` (정산 WC-16 A, 2026-12-12) |
| `SUBJECT_TYPE_CD` | `ST_CD` (시스템 SY-79 A, 2026-12-17) |
| `SUBJECT_REF_VAL` | `SR_VAL` (시스템 SY-79 A, 2026-12-17) |
| `WAREHOUSE_LOCATION_ID` | `WL_ID` (NS-47, 2026-12-20. 2026-12-21부터 씀) |
| `RETURNED_QTY_CONFIRMED_ADMIN_USER_ID` | `RQC_ADMIN_USER_ID` (NS-39, 2026-12-20. [대체] 컬럼명이 `COURIER_RETURNED_QTY_CONFIRMED_BY_ADMIN_USER_ID`로 정해져 아래 `CRQC_BY_ADMIN_USER_ID`로 바뀐다, NS-85) |
| `COURIER_RETURNED_QTY_CONFIRMED_BY_ADMIN_USER_ID` | `CRQC_BY_ADMIN_USER_ID` (NS-85, 2026-12-20. 2026-12-21부터 씀) |
| `SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID` | `SDC_BY_ADMIN_USER_ID` (NS-85, 2026-12-20. 2026-12-21부터 씀) |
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
- 공통코드 그룹 소유 도메인(`OWNER_DOMAIN_CD`) 값도 이 10개다. 여러 도메인이 공동으로 관리하는 그룹은 `SYS`, 한 도메인이 원본을 관리하고 다른 도메인이 참조·복사하는 그룹은 원본 관리 도메인이 소유한다(예: `MEMBER_TYPE`, `MEMBER_GRADE`는 `MBR`) (DG-7 C, NS-99).
- 하위 업무 영역을 나타내는 앞말은 유지한다: `SYS_ADMIN_`, `SYS_BATCH_`, `SYS_NOTIFICATION_`, `SYS_STAT_`, `SCM_SETTLEMENT_` (NS-17).
- 창고 관리 시스템을 뜻하는 "WMS"(요청 키 접두어 `WMS_COUNT:`, 컬럼 `WMS_INBOUND_ORDER_ID`)는 도메인 접두어가 아니라 그대로다.

### 분류어 (24개)

2026-12-20에 `_BY`를 더하고 뜻을 다시 정했다 (NS-9~NS-16). 그전에는 23개였다. 같은 분류어라도 업무 뜻·단위·정밀도가 다르면 타입이 다를 수 있다.

| 분류어 | 의미 | 타입 (표준 도메인) |
|---|---|---|
| `_ID` | 대리 키 | `BIGINT` (PK는 `AUTO_INCREMENT`). 예외: 관리자 로그인 아이디 `LOGIN_ID`는 문자 |
| `_NO` | 업무 번호, 전화·계좌·카드번호(평문·마스킹), 문서에 이미 붙은 번호 (NS-12, NS-15) | `VARCHAR` (`utf8mb4_bin`). 문서에 붙은 행 번호는 정수도 된다 |
| `_CD` | 우리가 정하고 관리하는 코드. 계약으로 받은 고객·영업소 코드 포함 (NS-14) | `VARCHAR` (`utf8mb4_bin`) |
| `_NM` | 이름 | `VARCHAR` |
| `_YN` | 여부 | `CHAR(1)` + CHECK |
| `_AMT` | 금액 | 원화 `DECIMAL(15,0)`, 외화·정밀 원가 `DECIMAL(18,4)`, AI 비용·단가(달러)만 `DECIMAL(12,6)` (AI-88 A) |
| `_QTY` | 수량 | 정수 `INT` (10자리 이상 `BIGINT`), 자재 소요량 `DECIMAL(12,4)` |
| `_CNT` | 횟수·건수, 정해서 세는 기간(개월·일·분) (NS-10) | `INT` |
| `_RT` | 퍼센트 (30 = 30%) (NS-16) | `INT`, `DECIMAL(5,2)` 등 업무 정밀도대로 |
| `_AT` | 시각 | `DATETIME(6)` (KST) |
| `_DT` | 일자 | `DATE` |
| `_CN` | 사람이나 외부가 적은 내용: 사유, 메모, 본문, 메시지 (NS-13) | `VARCHAR` / `TEXT` 계열 (MY-3 B) |
| `_DESC` | 그 행이 무엇인지 풀이하는 설명 (NS-13) | `VARCHAR` |
| `_URL` | 주소·경로 | `VARCHAR` (`utf8mb4_bin`) |
| `_ENC` | 암호문 | `VARBINARY(n)`. 큰 값은 `LONGBLOB` (소셜 응답 원문, 분리 보관 원문) (C-49, MY-2 A) |
| `_HASH` | 해시 값 | 검색용 HMAC·토큰 해시는 `BINARY(32)`, 비밀번호·PIN용 Argon2id는 `VARCHAR(255)` (C-70) |
| `_SN` | 우리가 매기는 순번·차수·순위 (NS-12) | `INT` |
| `_VAL` | 다른 분류어에 맞지 않는 값: 단위가 있는 측정값, 시스템 키·토큰·식별 값, 외부 원래 값 (NS-9, NS-10) | 업무별 (숫자·문자) |
| `_VER` | 버전: 행, 문서·구조, 앱·OS (NS-11) | 행 버전은 정수, 문서·구조는 정수나 문자, 앱·OS는 문자(`utf8mb4_bin`) |
| `_YM` | 연월 | `VARCHAR(6)` |
| `_JSON` | JSON 값 | `JSON` |
| `_IP` | IP 주소 | `VARCHAR(45)` (`utf8mb4_bin`) |
| `_ADDR` | 주소 (평문 도로명·지번 주소) | `VARCHAR` (2026-11-23 C-76) |
| `_BY` | 행위자 식별 값. 시스템 감사 컬럼(`CREATED_BY`, `UPDATED_BY`, `DELETED_BY`) 전용 (NS-9) | `VARCHAR(100)` |

- 분류어 바로 앞에 붙여 쓰는 꼴
  - 측정값은 단위를 적는다: `{단위}_VAL` (`WEIGHT_GRAM_VAL`, `FILE_SIZE_BYTE_VAL`).
  - 외부가 준 원래 값은 `_RAW_VAL`이다. 우리 코드로 바꾼 값은 `_CD`에 둔다 (NS-14). 논리명은 "{보낸 곳} 원래 {항목}"으로 쓴다: "PG 원래 결과 코드". "원본"은 원본 행 `ORIGINAL_`에만 쓴다 (NS-68).
  - 0~1 비율은 `_RATIO_VAL`이다 (NS-16).
- 전화·계좌·카드번호의 암호문·해시는 본체에 `NUMBER`를 남긴다: `MOBILE_PHONE_NUMBER_ENC` (C-80, NS-15).

### 허용 약어 [확정, NS-8]

테이블·컬럼의 본체는 풀 영단어로 쓰고, 아래 약어만 쓴다. 새 약어는 이 목록에 먼저 올린다.

| 구분 | 약어 |
|---|---|
| 업계·기술 | `SKU` `PG` `API` `UTM` `IP` `OS` `PC` `APP` `VIP` `VAT` `FDS` `CI` `MID` `MIME` `HEX` `SHA256` `MD` `NTS` `PII` `WMS` `AI`(인공지능, NS-116) |
| 단위 | `CM` `KG` `MM` |
| 공통 | `ADMIN` `MIN` `MAX` `ABS` `HIST` `STAT` `ATTR` `REF`(값 참조) |

- `PREV`, `EVAL`, `CALC`, `ALLOC`, `AUTH`, `BG`, `CS`는 쓰지 않는다. `AUTH`는 C-196에서 이미 쓰지 않기로 했다.

### 표준 단어 [확정, NS-1~NS-7, NS-24~NS-27, NS-32, NS-35, NS-41, NS-45, NS-48, NS-54, NS-59, NS-68, NS-75, NS-84]

하나의 업무 개념에는 하나의 단어를 쓴다. 컬럼 본체는 단수형이다. `SALES`, `TERMS`, `RIGHTS`, `HOURS`만 예외다.

**업무 대상**

| 단어 | 뜻 | 단어 | 뜻 |
|---|---|---|---|
| `MEMBER` | 가입한 회원 | `STYLE` | 상품 디자인 단위 |
| `CUSTOMER` | 회원·비회원 고객 | `SKU` | 컬러·사이즈별 판매·재고 단위 |
| `ADMIN_USER` | 관리자 계정 | `PRODUCT` | 상품을 뭉뚱그린 말 (합계, 대표명) |
| `ACCOUNT` | 로그인 계정, 은행 계좌 | `ORDER` / `ORDER_ITEM` | 주문 / 주문 안의 상품 |
| `SUPPLIER` | 상품·자재를 공급하는 협력사 | `VENDOR` | 외부 서비스 업체 |
| `COURIER` | 택배사 | `MOBILE_CARRIER` | 통신사 |
| `IDENTITY` | 사람이나 계정의 신원. 본인인증은 `IDENTITY_VERIFICATION`, 식별 값 `IDENTIFIER`와 구분 (NS-27) | `ATTRIBUTION` | 유입 경로 귀속: 어느 유입(UTM, 유입 사이트)에서 왔는지 (NS-27) |
| `ACCESS_RIGHT` | 계정 상태·역할·권한·담당 범위로 결정되는 접근 권한 (NS-41) | `PERMISSION` | 메뉴 × 동작 단위의 개별 권한 (NS-41) |
| `WAREHOUSE` | 출고 센터와 보관 센터를 포함한 창고 (NS-45) | `WAREHOUSE_LOCATION` | 구역·열·단·칸으로 정한 창고 안의 위치. 다른 업무의 위치는 `COURIER_LOCATION`처럼 앞말을 붙인다 (NS-45) |

**업무 행위와 상태**

| 단어 | 뜻 |
|---|---|
| `CONFIRM` | 확정 (구매 확정, 미수령 확정) |
| `VERIFY` / `VERIFICATION` | 맞는지 확인. 본인인증, 인증번호, 서명 검증, 포장 확인 |
| `AUTHENTICATION` | 로그인·결제 과정의 인증 |
| `REVIEW` / `INSPECT` | 검토·검수 심사 / 실물 검수 |
| `FAILURE` | 실패의 명사형. 완료된 행위는 `FAILED` |
| `CANCEL` | 기존 거래·요청·업무의 효력을 취소하는 행위. PG 결제 취소 명령 포함 (NS-32) |
| `REFUND` | 결제금 반환 또는 결제 청구 해소를 처리하는 업무. 매입 전 승인 취소, 계좌 송금, 예치금 환불, 차지백 인용 포함 (NS-32) |
| `RESTORE` | 사용하거나 차감한 적립금·예치금 등의 잔액을 원래대로 복원하는 행위. 신규 적립(`EARN`), 자금 지급(`PAYOUT`), 결제 환불(`REFUND`)과 구분 (NS-35) |
| `EARN` | 적립금을 새로 쌓는 일(적립). `ACCUMULATION`은 쓰지 않는다: `POINT_EARN_RT`, `POINT_EARN_EXCLUDED_YN` (NS-48). 회원 `MBR_GRADE.POINT_ACCUMULATION_RT`는 `POINT_EARN_RT`로 확정했고(NS-50, 2026-12-21 반영), 주문의 같은 칸 2개도 NS-61로 확정했다(2026-12-21 반영) |
| `SUSPEND` / `SUSPENSION` / `SUSPENDED` | 일시 중지의 동사형 / 명사형 / 완료. 사유와 시도에는 명사형: `PREORDER_SUSPENSION_REASON_CD` (NS-54) |
| `COMPARISON` | 비교. `COMPARE`는 쓰지 않는다: `COMPARISON_BASE_PRICE_AMT` (NS-54) |
| `PREORDER` | 예약 판매(입고 전 주문). 결제 전 재고 예약 `RESERVE`와 구분 (NS-54) |
| `CIELAB` | 표준 색 공간. `LAB`은 허용 약어가 아니다: `REFERENCE_CIELAB_L_VAL` (NS-54) |
| `INSTANT_DISCOUNT` | 조건 없는 즉시 할인. 쿠폰·프로모션 전체 `PROMOTION`과 구분 (NS-54). `TRUE_TO_SIZE`는 표준 단어가 아니라 용어집의 사이즈 체감 값이다 |
| `REVOKE` / `REVOCATION` / `REVOKED` | 회수·철회의 동사형 / 명사형 / 완료된 행위. 사유와 시도에는 명사형을 쓴다: `REVOCATION_REASON_CD`. `RETRACT`는 쓰지 않는다 (NS-59) |
| `RETIRED` | 사용이 종료된 상태. 업무 식별 값에서는 재사용 금지, 관리자 계정에서는 퇴사 (NS-41) |
| `CONSUMER_WITHDRAWAL` / `WITHDRAW` | 청약철회 / 회원 탈퇴 (2차 이후 새 칸, C-307 A) |
| `PAYOUT` | 지급. 앞말을 꼭 붙인다: `DEPOSIT_PAYOUT`, `AFFILIATE_PAYOUT` |
| `RETURN` / `COURIER_RETURN` | 고객 반품 / 배달하지 못해 돌아온 택배 반송. [보완, NS-84] 배송의 반송 칸과 값에 적용한다: `COURIER_RETURNED_QTY`, 값 `COURIER_RETURNED` |
| `RESERVE` / `ALLOCATE` / `COMMITMENT` / `HOLD` | 결제 전 예약 / 결제 후 할당 / 둘을 합친 재고 확보 / 진행 보류. [보완, NS-75] 예약(`RESERVED`)은 실물 재고 예약과 입고 예정 예약(`RESERVED_INBOUND`)을 포함한다. 결제 뒤 확보는 실물이 있으면 할당(`ALLOCATED`), 아직 입고되지 않았으면 입고 대기(`WAITING_INBOUND`)다. 재고에서 `HOLD`는 실물 재고 수량의 보류(`HOLD_QTY`)이고 주문 보류·출고 요청 보류와 구분한다 |
| `AVAILABLE` / `GENERAL_ORDERABLE` | 판매 가능(정상 − 예약 − 할당) / 일반 주문 가능(판매 가능 − 안전 재고 몫) (NS-75) |
| `RECONCILIATION` / `STOCKTAKE` | 대사(두 기록을 맞춰 보는 일, `RECON`은 허용 약어가 아님) / 실사(실물을 세는 일과 그 조정) (NS-75) |
| `REVERSE` / `REPOST` | 되돌림(이미 반영한 처리를 반대로 돌림. 원장 정정과 출고 되돌림 포함) / 정정 뒤 바른 값으로 다시 기록 (NS-75) |
| `BUCKET` | 수량 관리 항목. 현재고의 예약·할당 수량과 입고 예정의 확보 수량: `CHECKED_BUCKET_QTY`, `BUCKET_QTY_REDUCED_YN` (NS-75) |
| `RELATED` | 한 칸이 여러 참조 역할을 함께 가리킬 때의 관련 대상: `RELATED_STOCK_COMMITMENT_ID`. 역할이 하나면 그 역할 이름을 쓴다 (NS-75) |
| `SHIPMENT`·`SHIPPED` / `DELIVERY` | 출고 / 고객 배송. 기한 앞은 `SHIP`. `SHIPPING`은 쓰지 않는다 |
| `CARGO_SHIPMENT` | 해외 생산품 선적 (출고와 다름) |
| `INBOUND`·`OUTBOUND` / `RECEIPT` / `PICKUP` | 재고 방향 / 창고 입고 작업 / 회수. [보완, NS-84] 택배 인도에는 `RECEIPT`를 쓰지 않고 `HANDOVER`를 쓴다 |
| `DISPATCH` | 창고 출발(출고 확정) 사건과 그 되돌림: `DISPATCH_VOIDED`. 출고 단위 `SHIPMENT`와 구분 (NS-84) |
| `WAYBILL` / `TRACKING_NO` | 운송장(출고 `SHIPMENT_WAYBILL`, 회수 `PICKUP_WAYBILL`) / 운송장 번호. 운송장에 `INVOICE`를 쓰지 않는다: `WAYBILL_ISSUED_AT`. `TRACKING_NO`와 이름 잠금 키 `DLV_WAYBILL_NO:`는 그대로 (NS-84) |
| `RESHIPMENT` | 재발송. 명사형으로 쓰고 `RESHIP`은 쓰지 않는다: `RESHIPMENT_BASIS_CD`, 값 `MISSING_ITEM_RESHIPMENT` (NS-84) |
| `HANDOVER` | 택배사가 받는 사람에게 넘기는 인도: `DELIVERY_HANDOVER_METHOD_CD` (NS-84) |
| `PROMISED` / `AGREED` | 고객에게 한 약속 / 동의·합의 |
| `EXPECTED` / `PLANNED` / `SCHEDULED` / `TARGET` | 예상 / 계획 / 예약 실행 / 목표 |

### 테이블 이름 구조 [확정, NS-17, NS-18, NS-24, NS-29, NS-42]

`{접두어}_{업무 대상}_{세부 개념}_{유형}` 순서로 쓰고 유형 단어는 끝에 둔다. 이름에 `MASTER`를 쓰지 않고, 단순 매핑 테이블은 두 엔티티 이름을 잇는다 (`SYS_ADMIN_ROLE_PERMISSION`).

| 유형 | 뜻 | 패턴·예 |
|---|---|---|
| `DETAIL` | 본체와 1:1로 나눈 상세. `SUPPLEMENT`(부가), `CONTENT`, `PROCESSING`도 1:1이며 담는 내용으로 이름 붙인다. 쓴 순간의 값을 담는 1:1은 `SNAPSHOT`이다 (`PRM_REVIEW_WRITER_SNAPSHOT`, 규칙 5의 예외, 리뷰 PM-407 A) | `ORD_ORDER_DETAIL` |
| `ITEM` / `LINE` | 주문·배송의 구성 상품 / 발주·입고·작업 문서의 명세 줄 | `ORD_ORDER_ITEM` |
| `STATUS_HIST` | 상태 이력. 대상을 꼭 넣고, 대상 없는 이름은 범용 `SYS_STATUS_HIST`만 쓴다 | `ORD_ORDER_ITEM_STATUS_HIST` |
| `CHANGE_HIST` / `HIST` | 변경 전·후 이력 / 버전·적용 기간 이력 | `MBR_MEMBER_GRADE_CHANGE_HIST` / `PRD_PRICE_HIST` |
| `CHANGE` | 적용 대기·반영·철회를 처리하는 변경 1건. 지난 변경을 남기는 `CHANGE_HIST`와 구분 (NS-29) | `PRD_PRICE_APPLY_END_CHANGE` (옛 이름 `PRD_PRICE_END_CHANGE`) |
| `LOG` | 시스템 실행·접근·외부 연동 기록 | `SYS_ADMIN_ACTION_LOG` |
| `EVENT` / `RECORD` | 사건 자체의 내용을 담는 행 / 변경과 메모를 함께 담는 처리 기록 | `INV_STOCK_COMMITMENT_EVENT` / `ORD_ORDER_RECORD` |
| `LEDGER` | 증감 거래와 정정 | `INV_STOCK_LEDGER` |
| `STAT` / `SNAPSHOT` | 집계 / 특정 시점의 복사본. 주기가 있으면 유형 앞에 적는다. 운영 기반 통계는 아래 예외를 따른다 (NS-42) | `PRD_SKU_SALES_DAILY_STAT` (옛 이름 `PRD_SALES_DAILY_STAT`), `INV_STOCK_SNAPSHOT` |
| `REQUEST` / `RUN` | 처리할 요청 / 실행 1회 | `PAY_REFUND_REQUEST` / `INV_RECONCILIATION_RUN` |
| `INBOX` / `OUTBOX` | 외부에서 받은 이벤트 / 나중에 처리할 변경 신호 | `PAY_PG_WEBHOOK_INBOX` |
| `PLAN` / `STANDARD` / `EXCEPTION` / `SETTING` / `ARCHIVE` | 예정 / 기준 / 예외 / 설정 / 분리 보관 | `INV_INBOUND_PLAN` |

- **통계 테이블의 이름 (NS-42).** 업무 도메인의 집계는 `대상_집계 내용_주기_STAT`(`PRD_SKU_SALES_DAILY_STAT`), 운영 기반 통계는 `SYS_STAT_주기_대상`(`SYS_STAT_DAILY_SALES`, `SYS_STAT_DAILY_MEMBER`)으로 쓴다. `SYS_STAT_`으로 시작하는 통계 테이블은 끝에 `STAT`을 반복하지 않는다.
- **`DLV_SHIPMENT_STATUS_HIST`의 정의 (NS-18).** 출고 업무의 상태 이력이다. 여기서 `SHIPMENT`는 출고 요청(`DLV_SHIPMENT_REQUEST`)과 실제 출고(`DLV_SHIPMENT`)를 아우르는 업무 이름이다. 행마다 `SHIPMENT_REQUEST_ID`와 `SHIPMENT_ID` 중 정확히 하나만 채운다. 운송장 상태와 회수는 담지 않는다. 이름은 NS-38로 확정했고, 물리명은 2026-12-21 `DLV_SHIPMENT_STATUS_HIST`로 바꿨다(옛 이름 `DLV_STATUS_HIST`).
- 상태 이력의 대상은 엔티티 이름이 기본이다. 요청과 실행을 함께 기록하는 테이블만 업무 이름을 쓰고(`DLV_PICKUP_STATUS_HIST`도 같음), 설명에 대상을 모두 적는다.

### 컬럼 이름 구조 [확정, NS-19~NS-25, NS-31, NS-39, NS-49, NS-55, NS-58~NS-60, NS-68~NS-70, NS-73, NS-74, NS-79, NS-80, NS-82, NS-83, NS-85, NS-88, NS-89, NS-92, NS-93]

`{수식어}_{업무 대상}_{세부 개념·행위}_{분류어}` 순서로 쓴다.

**참조와 행위자**

| 경우 | 패턴 | 예 |
|---|---|---|
| 일반 FK | 참조하는 PK와 같은 이름. FK 제약 없이 값만 저장하는 참조도 같다 (NS-31) | `MEMBER_ID` |
| 두 테이블 중 하나를 가리키는 범용 참조 | 공통 이름을 쓰고, 어느 쪽인지 정하는 컬럼을 설명에 적는다. `WAYBILL_ID`는 출고 또는 회수 운송장을 가리킬 때만 쓴다 (NS-39) | `INV_STOCK_LEDGER.WAYBILL_ID` |
| 역할 FK | `{역할}_{PK}` | `PARENT_BRAND_ID` |
| 원본·원인·대상 | `ORIGINAL_` / `SOURCE_` / `TARGET_` | `SOURCE_SHIPMENT_ID`, `SOURCE_INQUIRY_ID` |
| 테이블명과 짝인 대상 행 | `TARGET_TABLE_NM` + `TARGET_ROW_ID` | 범용 이력 |
| 행위를 한 관리자 | `{과거분사}_BY_ADMIN_USER_ID` (NS-20) | `APPROVED_BY_ADMIN_USER_ID`, `PROCESSED_BY_ADMIN_USER_ID` |
| 담당·역할 관리자 | `{역할 명사}_ADMIN_USER_ID` | `RESPONSIBLE_ADMIN_USER_ID`, `OWNER_ADMIN_USER_ID` |
| 행위를 받은 관리자 | `TARGET_ADMIN_USER_ID` | 권한 변경 이력 |

**시각과 기한**

| 단어 | 뜻 | 예 |
|---|---|---|
| `{과거분사}_AT` | 실제로 일어난 시각 | `SHIPPED_AT` |
| `START` / `END` | 정해 둔 기간. 가격·기준값의 적용 기간은 `APPLY_START`/`APPLY_END` | `SALE_START_AT` |
| `STARTED` / `ENDED` | 실제로 시작·끝난 시각 | `FIRST_SALE_STARTED_AT` |
| `VALID_FROM` / `VALID_TO` | 권한·인증의 효력 기간 | `VALID_FROM_AT` |
| `DUE` | 돈·물건·서류 등을 이행해야 하는 기한 (법정 기한 포함) | `REFUND_DUE_DT`, `PAYMENT_DUE_AT` |
| `DEADLINE` | 신청·통지·반영 같은 절차의 최종 마감. 지났다고 반드시 권리를 잃거나 접수가 안 되는 것은 아니다. 지난 뒤의 처리는 컬럼 설명에 적는다 | `APPLY_DEADLINE_AT` |
| `CUTOFF` | 포함 여부를 가르는 기준 시각 | `COMPARISON_CUTOFF_AT` |
| `UNTIL` | 이때까지 허용하거나 보존 | `RETAIN_UNTIL_AT` |
| `EXPIRES` / `EXPIRED` | 만료될 시각 / 만료 처리한 시각 | `TOKEN_EXPIRES_AT` / `EXPIRED_AT` |

- 기한·기간 단어는 업무 뜻에 따라 고르고, 뜻이 같을 때만 하나로 맞춘다 (NS-22).

**값의 시점**

| 단어 | 뜻 | 예 |
|---|---|---|
| `BEFORE` / `AFTER` | 한 번의 변경에서 전과 후 | `BEFORE_STATUS_CD` |
| `PREVIOUS` / `NEXT` | 바로 앞 / 다음의 행·버전·값 | `PREVIOUS_PASSWORD_HASH` |
| `INITIAL` / `CURRENT` | 처음 정한 값 / 지금 값 | `INITIAL_PLANNED_QTY` |
| `FIRST` / `LAST` | 처음 / 마지막으로 일어난 시각·순서 | `FIRST_RECEIVED_AT` |
| `RECENT` | 최근 n일처럼 기간으로 모은 값 | `RECENT_30_DAY_SALES_QTY` |

- `NEW`는 "신규"(신규 회원 등)에만 쓴다.
- **사본 (NS-23).** 원본 이름을 그대로 쓰고 논리명에 "주문 당시"처럼 시점을 적는다. 주문처럼 테이블 전체가 사본이면 `SNAPSHOT_`을 붙이지 않는다. 같은 테이블에 같은 항목의 현재 값과 과거 시점의 복사 값이 함께 있을 때만 `SNAPSHOT_`을 앞에 붙일 수 있다 (`GRADE_CD`와 `SNAPSHOT_GRADE_CD`). 변경 전·후와 직전 값에는 쓰지 않는다.
- 캐시 컬럼은 물리명에 표시하지 않는다. 원장·이력을 계산해 따로 저장하는 칸의 한글 논리명은 "업무 이름 (캐시)"로 쓰고("현재 정가 (캐시)", "창고 이동 출발 수량 (캐시)"), 원화·%·구현 방식은 이름에서 빼되 현재·최근·다음 예약·기준처럼 뜻을 가르는 말은 남긴다. 갱신 시각은 `…_CACHE_UPDATED_AT`("… 캐시 갱신 일시")이고 캐시가 아니다 (NS-111, 1차 49개).
- 단가와 줄 합계는 논리명의 "(1개)"·"(줄 합계)"로 구분한다 (OC-384 B).
- **여러 행 유형을 담는 테이블 (NS-49).** 행 유형 코드(`DEVICE_SESSION_TYPE_CD` 등)로 여러 종류의 행을 담는 테이블에서 특정 행 유형에만 쓰는 컬럼은 그 유형의 이름을 접두어로 명시한다(기기·세션의 토큰 행 `REFRESH_TOKEN_ISSUED_AT`, 외부 신원 확인 로그의 본인인증 행 `VERIFICATION_COMPLETED_AT`). 모든 유형이 함께 쓰는 컬럼(`MEMBER_ID`)에는 붙이지 않는다. 일부 컬럼에만 붙이지 않고 그 유형의 컬럼에는 모두 붙인다.
- **컬럼명 확정 (NS-50).** 회원 1차 컬럼 247개의 물리명을 확정했다(유지 205개, 변경 42개, 2026-12-21 반영). 목록은 명명규칙 결정 기록 8장이다. 실제로 바꿀 때 `MASKED_CARD_NO`와 `PROVIDER_ERROR_RAW_VAL`은 지금 문자 정렬 규칙 그대로인지 확인한다. DDL 생성기는 이름 끝이 `_CD`·`_NO`이면 대소문자를 구분하는 정렬로 만들기 때문이고, 정렬 규칙 변경은 승인하지 않았다.
- **분류 단어와 사용 권리 기간 (NS-55).** 분류는 `TYPE`을 쓴다(`BRAND_TYPE_CD`). 한 테이블에 분류가 둘일 때만 다른 하나에 `KIND`를 쓴다(미디어 배치 유형 `MEDIA_TYPE_CD`와 파일 종류 `MEDIA_KIND_CD`). 사용 권리의 효력 기간도 `VALID_FROM`/`VALID_TO`다(`USAGE_VALID_FROM_AT`, `USAGE_VALID_TO_AT`).
- **제약·인덱스 전용 약어 (NS-56).** 표시 내용 이력 UNIQUE에 `SDCT`(`STYLE_DISPLAY_CONTENT_TYPE_CD`)와 `CV`(`CONTENT_VER`)를 쓴다. 컬럼 이름에는 쓰지 않고, 위 약어 사전에는 실제 이름을 바꿀 때 더한다.
- **상품 컬럼명 확정 (NS-53).** 상품 1차 컬럼 595개의 물리명을 확정했다(유지 516개, 변경 79개, 2026-12-21 반영). 상품 1차의 가격 적용 전 철회는 `REVOKE`, 청약철회 제한은 `CONSUMER_WITHDRAWAL_`로 바꾼다(회원 C-307 A를 상품 1차에 대해 바꿈). 함께 바꿀 코드 그룹 10개·값 6개의 새 이름도 정했다(`PRICE_WITHDRAWAL_REASON` → `PRICE_REVOCATION_REASON`, `STYLE_STAGE.DROPPED` → `PRE_LAUNCH_CANCELED` 등, 목록은 결정 기록 8장). 다른 도메인 후보는 그 도메인 검토 때 정한다.
- **주문 컬럼명 확정 (NS-61, NS-63).** 주문 1차 컬럼 301개의 물리명을 확정했다(유지 263개, 변경 38개, 2026-12-21 반영). 메모 철회는 `REVOKE`, 청약철회 제한은 `CONSUMER_WITHDRAWAL_`, 이력의 원인은 `SOURCE_`로 쓴다. 실제로 바꿀 때 결제 참조 컬럼 2개(`ORDER_CHANGE_HIST_ID` → `ADDRESS_CHANGE_ORDER_RECORD_ID`), 주문 처리 기록의 JSON 키 `SHIPPED_AT`, 공통코드 시드 "쓰는 컬럼" 5행, 코드 값 `RETRACT` → `REVOKE`, 제약·인덱스 이름을 함께 바꾼다. 목록은 결정 기록 8장과 9장이다.
- **주문 복합 FK 약어 (NS-60).** 주문 상품 상태 이력의 자동 구매 확정 기준 FK·인덱스에 `ACB_OISH_ID`를 쓴다. 컬럼 이름에는 쓰지 않는다.
- **결제 컬럼명 확정 (NS-66, NS-71).** 결제 1차 컬럼 366개의 물리명을 확정했다(유지 305개, 변경 61개, 2026-12-21 반영). 돈을 돌려주는 일은 `REFUND`, 실제 PG 취소는 `CANCEL`, 결제 과정의 인증은 `AUTHENTICATION`, 면세는 `TAX_EXEMPT`로 쓴다. 예외를 처리한 관리자처럼 처리를 끝낸 시각과 함께 채우는 칸은 `…_RESOLVED_BY_ADMIN_USER_ID`다(NS-20 보완). 함께 바꿀 공통코드 그룹 7개·값 6개와 결제 표시 상태의 화면 글자("취소" → "환불")도 정했다(`PAYMENT_CANCEL_STATUS` → `PAYMENT_REFUND_STATUS`, `CANCELED` → `REFUNDED` 등). 목록은 결정 기록 8장과 9장이다.
- **재고 컬럼명 확정 (NS-73, NS-76).** 재고 1차 컬럼 284개의 물리명을 확정했다(유지 255개, 변경 29개, 2026-12-21 반영). 원장의 원인 칸 8개(`SHIPMENT_ID`, `WAYBILL_ID` 등)는 NS-39와 2차 원장 이름에 맞춰 물리명을 유지하고 한글 논리명 "원인 ~ / 관련 ~"으로 가른다. 마지막 생산 입고 일시는 `LAST_PRODUCTION_INBOUND_AT`, 확보의 마지막 진입 시각은 상태 값 이름에 `LAST_`를 붙인다(`LAST_WAITING_INBOUND_AT`). 64자를 넘는 CHECK 2개는 생성기 해시 규칙을 쓰고 새 약어는 두지 않는다. 함께 바꿀 공통코드 그룹 1개·값 13개(`INBOUND_CLOSE_REASON` → `INBOUND_PLAN_CLOSE_REASON`, `INTERNAL_RECON_*` → `INTERNAL_RECONCILIATION_*` 등)와 대사 유형 칸 2개의 길이 `VARCHAR(30)` → `VARCHAR(40)`(정렬 그대로)도 정했다. 중복 방지 키 `WITHDRAW_RETURN:`, `WITHDRAW:`, `SCHED:` 형식은 바꾸지 않는다. 목록은 결정 기록 8장과 9장이다.
- **공급·정산 컬럼명 확정 (NS-79, NS-81).** 창고·창고 로케이션 1차 컬럼 49개의 물리명을 확정했다(유지 44개, 변경 5개, 2026-12-21 반영). 송장 표시 이름은 출고 송장의 보내는 사람이자 회수 접수의 받는 사람이라 `WAYBILL_DISPLAY_NM`, 평문 대표 전화번호는 `REPRESENTATIVE_PHONE_NO`, 택배사 계약 칸은 `COURIER_CUSTOMER_CD`·`COURIER_PICKUP_BRANCH_CD`(배송 검토에서 합의)다. `WAREHOUSE_LOCATION_ID`와 참조 칸 15개는 NS-47 그대로다. 바뀌는 제약·인덱스 이름 22개는 모두 64자 이하라 새 약어가 없다.
- **배송 컬럼명 확정 (NS-82, NS-86).** 배송 1차 컬럼 231개의 물리명을 확정했다(유지 181개, 변경 50개 중 NS-39 기존 확정 9개, 2026-12-21 반영). 공통 컬럼 40개는 출고에 개인정보 보유 칸 4개가 있어 출고 10개, 나머지 테이블 6개다. `HELD_AT`·`SHIPMENT_HOLD_REASON_CD`는 주문 NS-61처럼 물리명을 두고 논리명에 "마지막"을 붙인다. 재발송 수량 캐시는 요청 수량이라 `…_RESHIPMENT_REQUEST_QTY`, 재발송 대신 취소한 수량은 `CANCELED_INSTEAD_OF_RESHIPMENT_QTY`, 인도 방법은 `DELIVERY_HANDOVER_METHOD_CD`다. `TRACKING_NO`, 이름 잠금 키 `DLV_WAYBILL_NO:`, 재고 원장의 범용 `WAYBILL_ID`, `PICKED_UP`·`PICKED_UP_AT`은 그대로다. 바뀌는 제약·인덱스 이름 120개 중 64자를 넘는 5개는 `REQ`와 새 약어 `SDC_BY_ADMIN_USER_ID`·`CRQC_BY_ADMIN_USER_ID`(NS-85)로 줄인다.
- **운영 기반 컬럼명 확정 (NS-88, NS-90).** 운영 기반 1차 컬럼 555개의 물리명을 확정했다(유지 515개, 변경 40개 중 NS-44 기존 확정 PK 2개, 2026-12-21 반영). 공통 컬럼 179개는 따로 둔다. 관리자 인증 실패 횟수는 비밀번호와 2차 인증 실패를 함께 세므로 `CONSECUTIVE_AUTHENTICATION_FAILURE_CNT`다. 역할·권한 키는 `ADMIN_ROLE_ID`·`ADMIN_PERMISSION_ID`(NS-19), 범용 로그의 대상 행은 `TARGET_ROW_ID`(NS-24), 회수 사유는 `REVOCATION_REASON_CD`(NS-26)다. 알림 발송 `SENT_AT`은 업체가 접수했을 때 업체가 준 시각만 담으므로 `VENDOR_ACCEPTED_AT`("업체 접수 일시")이고, 설계 설명을 구현에 맞춰 고친다. 상태 변경 사유 메모의 논리명은 주문·운영 기반·배송 모두 "상태 변경 상세 사유"다(배송 NS-83 정정). 바뀌는 제약·인덱스 이름은 56개(가장 긴 것 64자, 새 약어 없음)이고, 식만 고칠 것은 14개다.
- **결제 제약·인덱스 약어 (NS-69).** 새 약어 `SOURCE_SRI_ID`를 두고 `ACCT`, `MCR_ADMIN_USER_ID`를 이어 쓴다. 컬럼 이름에는 쓰지 않는다.
- **이름을 바꿔도 문자 정렬은 그대로 (NS-70).** 정렬은 컬럼 이름으로 정해지므로, 이름을 바꾸면 비교 방식이 달라질 수 있는 컬럼은 (테이블, 컬럼) 예외 목록으로 지금 정렬을 지킨다. DDL 생성기와 정의서 생성기가 같은 목록을 쓰고, 바꾸기 전과 뒤의 DDL 정렬을 자동으로 비교한다. 대상은 결제 9개, 회원 2개, 공급·정산 1개(`SCM_WAREHOUSE.REPRESENTATIVE_PHONE_NO`, NS-81), 배송 1개(`DLV_SHIPMENT_WAYBILL.DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL`, NS-86), 운영 기반 1개(`SYS_NOTIFICATION_SEND.VENDOR_RESULT_CODE_RAW_VAL`, NS-90)다(2026-12-21 반영).
- **공통코드 코드 이름 (공통코드 CM-57).** 정식 배포 전(IM-4 A) 명명 표준화에서만 업무 뜻이 같은 공통코드 그룹 코드와 코드 값을 바꿀 수 있다. 그룹 ID·코드 ID는 그대로 두고 표시명·설명, 정의서, 생성기, 제약조건, 시드, 프로그램, 시험 데이터를 함께 맞춘다. 정식 배포 뒤에는 CM-22 A대로 코드 문자열을 바꾸거나 재사용하지 않고, 표시명·설명 수정은 CM-19 A·CM-20 A를 따른다. 업무 뜻이 달라지면 새 코드를 발급한다.
- **공통코드 그룹 이름 (NS-99).** 그룹 이름은 따로 조회해도 업무 대상과 뜻을 알 수 있게 짓는다(예: `HOLD_REASON` → `ORDER_HOLD_REASON`). 코드값이 같다는 이유만으로 그룹을 합치지 않고, 공유 여부는 업무 뜻·사용 대상·허용값 범위·관리 주체·앞으로 따로 바뀔 가능성을 함께 보고 정한다. 결과 그룹은 `SUCCESS`/`FAILED`, 진행 상태는 `RUNNING`처럼 문법을 맞추되 모든 값에 기계적으로 강제하지 않는다 (NS-97).
- **정책 키 이름 (NS-107).** 정책 키는 컬럼명과 따로 짓고 컬럼 분류어(`_AMT`, `_CNT`, `_RT`)를 붙이지 않는다. 단위는 단위 칸(ATTR2)에 둔다. 확정 컬럼과 바로 이어지거나 뜻 구분에 필요하면 예외(`NOTICE_REGULATION_REVISION_DT`).
  - 기간·시간: `PERIOD` 기간, `RETENTION_PERIOD` 보관 기간, `VALID_PERIOD` 유효 기간, `GRACE_PERIOD` 유예 기간, `WAIT` 대기 시간, `TIMEOUT` 처리 제한 시간(뜻은 정책마다 설명), `INTERVAL` 간격, `CYCLE` 주기, `DUE` 이행 기한, `CUTOFF_TIME` 마감 시각.
  - 상한·기준: `MAX` 재시도·시도·재발송 최대 횟수, `MAX_COUNT` 목록 개수 상한, `LIMIT` 허용 한도, `COUNT` 판정·알림 기준 횟수·개수(무엇을 세는지 이름에 드러냄), `THRESHOLD` 기준 금액 등 임계값.
  - 기존 `DAYS`·`HOURS`·`MINUTES`·`MONTHS` 표기는 단위 칸과 같아 유지하고, 새 키에는 뜻 구분에 필요할 때만 쓴다. 실패 명사는 `FAILURE`(NS-24). 정책 그룹만으로 대상이 분명하면 도메인 접두어를 반복하지 않는다(기존 `STAT_`는 유지).
  - 한글명: 개인정보는 "보유", 로그·행 데이터는 "보관". 중요한 업무 범위·한정 조건은 괄호여도 남기고(예: "단순 변심 반품 배송비 (편도)"), 공식·법정 용어는 일반 용어로 바꾸지 않는다.
- **논리명 (NS-58).** 논리명은 핵심 뜻만 간결하게 쓴다. 대리 PK·FK는 "ID", 업무 번호는 "번호"로 쓴다. 반복되는 수식어와 설명은 빼되 업무 대상을 가르는 핵심 수식어는 둔다. 한글·영문 논리명의 뜻을 맞추고 띄어쓰기는 용어집을 따른다. 공통 컬럼은 모든 도메인에서 같은 논리명을 쓴다(`ROW_VER` "행 버전"). 고유성·NULL 뜻·계산 기준·구현 방식은 컬럼 설명에 둔다. 미확정 표시와 업무 규칙도 컬럼명 검토 때 함께 본다. `DUE`는 "기한", `EXPIRED`는 "만료 처리", `_DT`는 "~일", 이력의 `SOURCE_`는 "원인 ~"으로 쓴다(NS-59). 회원 1차 95개(NS-52), 주문 1차 113개(NS-62), 결제 1차 120개(NS-67), 재고 1차 112개(NS-74), 공급·정산 1차 17개(NS-80), 배송 1차 125개(NS-83), 운영 기반 1차 149개(NS-89), 상품 1차 250개(NS-110, NS-57 검토를 확정, NS-53 이름과 다른 58개 중 54개는 바꾸고 4개는 유지, 세트 구성 4개는 지금 이름 유지, `AFTER_SERVICE_MANAGER_NM`은 "A/S 책임자명")를 확정했다. 공통 컬럼 논리명은 NS-93으로 모든 도메인 203개를 맞춘다.

### 이름을 실제로 바꿀 때 [확정, NS-40]

테이블명과 컬럼명은 문자열 데이터로도 저장된다. 이름을 바꾸는 단계에서 아래를 전수 검증한다.

- 공통코드와 CHECK 제약의 코드값, 공통코드 사용 컬럼 목록
- 알림 업무 참조 유형
- 범용 상태 이력의 대상 테이블명
- 관리자 감사 로그
- 재사용 금지 값과 분리 보관 대상
- 배치·검증 SQL·시드 데이터

과거 기록의 원본을 보존해야 하면 일괄 치환하지 않고, 이름 매핑이나 호환 방안을 검토한다.

실제 반영은 통합 변경 목록 `docs/db/naming/approved_changes.json`(표로 본 판 `approved_changes.tsv`, 승인 밖 `pending_changes.tsv`)을 따른다 (NS-113). 목록은 명명규칙 결정 기록과 기준 커밋 스키마에서 `python3 tools/pdfgen/naming/changes.py docs/db/naming`이 만드는 파생 자료이고 손으로 고치지 않는다. 승인 근거는 결정 기록뿐이다. 한 행은 한 변경 대상(칸, 제약·인덱스, 공통코드 그룹·값, 사용 컬럼 매핑)이고 테이블·컬럼·그룹 ID·코드 ID·(`TABLE_NM`, `COLUMN_NM`)로 찾는다. 반영 전에는 반영 상태가 "미반영"이고, 다른 세션 결과를 기다리는 집계는 "검증 대기"다. 정렬 예외 14개는 변경이 아니라 보존 항목이다.

2026-12-21 목록 v2 (2차 정정, 결정 기록 `orig/89`): v1(SHA-256 `804a3632…`)은 `docs/db/naming/archive/v1_2026-12-21_804a3632/`에 보존하고, v1과의 차이는 `approved_changes_diff_v1_v2.tsv`로 본다. 각 행의 `기록 유형` 칸이 기존 승인 유지, 기존 승인 기록 정정(그룹 ID, 식 변경 표시), 기존 결정 반영 누락 보완(테이블 한글 논리명 18개, 공통코드 한글명 4개, 설명 안의 확정 이름), 추가 승인(NS-114), 연계 반영, 보류 유지를 가른다. 같은 대상의 여러 속성은 한 행에 모으므로 고유 대상 수와 변경 속성 수를 따로 센다. 설계 설명·정책명세의 확정 참조 이름, 관리자 화면 문구, 생성기 기술 보완은 스키마 구조 변경과 따로 `supplement_changes.tsv`에 둔다.

- **식 변경.** 승인된 컬럼명·참조 부모·코드값 때문에 제약·인덱스와 생성 컬럼의 식이 바뀌면 그 행의 `변경 속성`에 `제약 식` 또는 `생성 컬럼 식`을 적는다. 식의 업무 의미는 바꾸지 않는다.
- **업무 참조 유형 값의 영문명 (NS-114).** 업무 참조 유형(`NOTIFICATION_BUSINESS_REF_TYPE`) 값은 코드값과 영문명 모두 확정 테이블 이름이다 (`DLV_SHIPMENT_WAYBILL`).
- **관리자 화면 문구 (NS-115).** 상품 메뉴는 "상품 등록·심사"이고, 결제 상세 금액은 "환불 처리 중 금액"·"환불 가능 잔액", 주문 대시보드는 "청약철회 반품 확인 (주문 상품)"이다. 상품 사진·영상 검수, 입고 검수, 알림 문구 검수는 "검수" 그대로다.

### 컬럼명 검토와 함께 확정한 설계 결정 [확정, NS-64, NS-65, NS-70~NS-72, NS-76~NS-78, NS-81, NS-86, NS-87, NS-90, NS-91, NS-94~NS-109]

이름, 공통코드, 칸 길이, 정책 키, 미확정 표시는 2026-12-21에 반영했다(승인 목록 v2). 동작을 바꾸는 항목(NS-64, NS-65, NS-77 등)이 끝났는지는 `docs/db/stabilization/과제목록_1차안정화.tsv`에서 본다. 거기서 닫히기 전에는 해결된 것으로 표시하지 않는다. 자세한 내용은 결정 기록 9장이다.

- **주문 이미지 보존 (NS-64).** 주문 데이터가 남아 있는 동안 구매 당시 이미지를 지우지 않는다. 정리 배치는 지우기 직전에 그 이미지를 쓰는 주문을 확인하고, 남아 있으면 `FILE_RETAIN_UNTIL_AT`을 그 주문들의 실제 보존 만료일 중 가장 늦은 날로 미룬다. 날짜가 지나도 주문이 남아 있으면 지우지 않는다. 주문마다 복사하지 않고 새 테이블·컬럼·인덱스도 두지 않는다 (주문 5-3 A 보완, 상품 PC-179 A·구현 IM-747 A 변경, 배치 BT-77 A 보완).
- **사용 권리가 끝난 이미지 (NS-64).** 대체 이미지로 보이고, API 응답에 원래 주소를 넣지 않으며, 직접 주소와 캐시·CDN으로도 열리지 않게 한다. 이미 삭제 처리한 이미지에도 권리 철회와 허용 종료일을 기록할 수 있게 한다. 파일을 보관해도 되는지는 법률 확인 사항이다.
- **처리방침과 미확정 표시 (NS-65).** 처리방침에 부정 거래·재판매 확인 목적, 주문 요청 IP 3개월, 결제 요청 IP 6개월, 배송지 변경 요청 IP·기기 값 3개월, 거래가 끝난 날부터 5년을 적는다. 주문 정의서의 미확정 표시와 낡은 설명 4건도 정리한다. 세무·법률 확인 사항은 미확정으로 따로 둔다.
- **결제 기록 정정과 미확정 표시 (NS-72).** 배송지 변경 기록을 가리키는 결제 컬럼은 `PAY_PAYMENT_SUPPLEMENT`와 `PAY_REFUND_REQUEST`에 있다(NS-63에 `PAY_PAYMENT`로 적은 것을 정정). 미확정 표시는 `PAY_PG_SETTING.CARD_COMPANY_CD`만 풀고, 계약 PG·세무·법무 확인이 필요한 컬럼 10개와 제약 3개는 그대로 둔다. 닫힌 확인 사항은 노란색에서 빼고, 노란색 표시와 확정 체크는 따로 본다.

- **재고 입고·출고 일시 바로잡기 (NS-77).** 새 정책이 아니라 기존 설계(재고 IC-1 A, IC-79 A)와 구현의 불일치다. 마지막 생산 입고 일시와 마지막 실물 출고 일시는 창고 이동 도착·출발 때 고치지 않는다. 기초 재고 입력은 이전 시스템 값을 옮기는 경로라 그대로 둔다. 관리자 정렬 이름은 "최근 생산 입고 순", 재고 상세 표시는 "마지막 생산 입고"이고 정렬 방식은 그대로다.
- **재고 미확정 표시 (NS-78).** 관리자 FK 6개, `PROCESSED_AT`, 확보 정정 칸 4개, `BATCH_RUN_ID`의 표시를 푼다. `CLAIM_ITEM_ID`(2차), `PLANNED_RECEIPT_ID`·`OPEN_WAREHOUSE_WORK_CNT`(4차)는 이름은 확정했고 사용 차수가 남아 표시를 둔다. 4차 사은품·운영자재 표본 검수와 수불 원장 세무 보존 기간은 확인 필요로 둔다. 출발 뒤 하나도 도착하지 않은 창고 이동의 종료 사유는 재고 결정 번호로 따로 묻는다.
- **공급·정산 미확정 표시와 연계 변경 (NS-81).** 창고 확인 목록의 "2차 WMS 본 설계"는 창고 본 설계 WC-129~WC-194로 정해져 닫고(사용 차수 4차), "테이블 이름 4개 모두 후보"는 1차 2개만 NS-46으로 확정된 것으로 고친다. 택배사 계약 칸 2개의 확인 필요와 "1차 생성 (4차 사용)" 칸 4개의 차수 표시는 둔다. 창고 정의서의 확정 칸 체크는 이번 범위가 아니다.
- **배송 공통코드와 공유 그룹 (NS-86).** CM-57 A로 그룹 이름 8개와 값 글자 12종(행 16개)을 바꾼다(그룹 ID·값 ID 그대로). 주문 상품 상태 `RETURNED`는 고객 반품이라 그대로, `CLAIM_WITHDRAWN`·`CUSTOMER_WITHDRAWN`은 고객 지원 검토 때 정한다. 1차 칸 이름을 바꿔도 2차 추적 이벤트가 같은 그룹을 쓰도록 2차 칸 2개(`WAYBILL_STATUS_CD`, `RECEIPT_METHOD_CD`)는 이름을 두고 재사용 목록으로 새 1차 칸을 가리킨다(A안). 정책 키 `DELIVERY_TARGET_DAYS_MISSING_RESHIP`이 그룹·값 글자를 읽으므로 함께 바꾼다.
- **배송 미확정 표시와 재발송 캐시 (NS-87).** 컬럼 7개, 제약 행 6개(실제 8개), 코드 값 3종(행 4개)의 표시를 푼다. 택배사 계약과 2차 몫의 확인 사항은 둔다. 재발송 요청 수량 캐시는 1차에 차감 기능 자체가 없어(재발송 줄의 결품 409는 확보를 찾지 못한 결과) 2차 구현 대상으로 둔다. 코드를 읽고 판단했고 실행 시험은 하지 않았다.
- **운영 기반 공통코드와 정책 키 (NS-90).** CM-57 A로 그룹 이름 6개(`REVOCATION_REASON`, `ACCESS_RIGHT_CHANGE_TYPE`·`_REASON`, `RETIRED_KEY_TYPE`, `RETIREMENT_REASON`, `VERIFICATION_INVALIDATION_REASON`)와 값 2종 3행(`FAILED_ATTEMPT_LIMIT`, `COURIER_HOLIDAY`)을 바꾼다(ID 그대로). `VERIFICATION_INVALIDATION_REASON`은 `sys/data.py`의 그룹 이름 직접 지정 키도 함께 바꾼다. 정책 키 `LOGIN_FAIL_LIMIT`, `PERMISSION_HISTORY_RETENTION_PERIOD`, `PII_ACCESS_REVIEW_LOGIN_FAILURE_CNT`는 뜻과 이름이 어긋나지만 전체 도메인의 정책 키 검토 때 함께 본다.
- **운영 기반 미확정 표시와 설계·구현 불일치 (NS-91).** 관리자·배치·시스템·알림·통계 확인 목록의 "테이블 이름 후보" 6개를 푼다(NS-43에서 이미 정함). 법무·세무·업체 계약과 후속 차수 확인은 둔다. 해시 키 버전 칸의 타입이 테이블마다 다른 것은 타입 표준화 후보로만 기록한다.
- **전 도메인 공통 컬럼 13종 (NS-92, NS-93).** 1차 86개 테이블의 공통 컬럼 591개(감사 6종 × 86, 논리 삭제 3종 × 13, 개인정보 보유 4종 × 9)는 물리명을 모두 그대로 둔다. 논리명은 5종 203개만 바꾼다: `CREATED_BY` "생성 행위자 식별 값", `UPDATED_BY` "최종 수정 행위자 식별 값", `DELETED_BY` "삭제 행위자 식별 값", `PII_RETENTION_BASE_DT` "개인정보 보유 기산일", `PII_RETENTION_END_DT` "개인정보 보유 만료일". 나머지 8종 388개는 그대로다.
- **공통 설명 보완과 MY-1 정정 (NS-94).** 보유 만료일 공통 설명은 "개인정보 보유 기간의 마지막 날. 만료일을 직접 기준으로 사용하는 경우 다음 날부터 파기 대상에 포함된다. 실제 파기 기준과 처리 방식은 테이블별 확정 정책을 따른다."(6장 개인정보 보유·파기). 회원 가입의 수정 감사 칸은 처음에 NULL이고 MY-1 반영 요약의 `UPDATED_BY`는 문서 오류다(5장 행위자). 보유 기간·파기 정책은 바꾸지 않는다.
- **공통 컬럼 미확정 표시와 검토 후보 (NS-95).** `PII_RETENTION_BASE_DT`의 "이름 후보"는 해제한다(정의서·렌더러 표시 제거는 전체 반영 때). 법률적 적정성·법정 근거·법무·세무 확인과 후속 차수 정책은 그대로 둔다. 검토 후보(변경 승인 아님): `SYS_PII_ARCHIVE.PII_PURGED_AT` 미사용, `MBR_MEMBER` 보유 칸 4개 1차 미사용, `MBR_MEMBER.PII_RETENTION_REASON_CD` CHECK 없음(근거 결정 번호 못 찾음), 행위자 식별 값의 대소문자 비교. 같은 정의가 생성기 23개 파일 69곳(감사), 12개 파일 24곳(보유)에 복사돼 있어 반영 때 함께 고친다(목록은 NS-95).
- **1차 공통코드 그룹명 (NS-96).** 그룹 284개 중 기존 확정 32개에 더해 54개를 바꾼다(확정 컬럼명을 따르는 7, 제시안 채택 18, 추가 29). 모두 86개 변경, 198개 유지. 그룹 ID는 그대로다.
- **1차 공통코드 값 (NS-97).** 값 1,826행 중 기존 확정 45행에 더해 16행을 바꾼다(모두 61행, 유지 1,765행). 재고 대사 실패 사유 102227은 NS-76의 `CANCELED` 대신 `ABORTED`(관리자 중단)로 다시 정했다. 환불 사유 101997·101998 `CUSTOMER_WITHDRAWAL_REFUND`는 고객 취소와 청약철회를 함께 담아 그대로 둔다.
- **공통코드 한글명 (NS-98).** 그룹 한글명 46개, 값 한글명 18개를 바꾼다. 업무 참조 유형 값의 한글명은 물리 테이블명 대신 업무 이름으로 쓰고(예: `ORD_ORDER` "주문"), 3차 테이블 6개는 후보로 둔다. "(생성 컬럼)" 같은 괄호는 설명으로 옮긴다.
- **코드값 길이에 맞춘 컬럼 길이 (NS-100).** 의미 있는 코드를 억지로 줄이지 않고 담는 칸을 넓힌다: 회원 저장 결제수단 카드사 `VARCHAR(20)`, 보유 사유 칸 9개 모두 `VARCHAR(40)`, 결제 실패 사유 `VARCHAR(40)`, 결과 확정 경로 2칸 `VARCHAR(30)`. CHECK 허용값은 그대로다.
- **공통코드 시드 무결성 (NS-101).** 시드 생성기는 합쳐진 CHECK 안의 값 목록도 읽어야 한다. 그래서 회원 탈퇴 직권 사유 3개(101041, 101042, 101052)를 시드에 넣고, CHECK 표시 5개를 Y로 바꾼다. 서명 검증 결과(1289)는 공유 그룹이라 소유 `SYS`다.
- **공통코드 참조 문자열 (NS-102, NS-112 정정).** 공통코드에 글자로 저장된 테이블·컬럼 이름 120행(사용 컬럼 표 107, 데이터 변경 대상 11, 상태 이력 대상 1, 업무 참조 유형 1)을 확정 이름으로 맞춘다. 사용 컬럼 표 107행은 테이블명만 54, 컬럼명만 32, 둘 다 21이다(NS-102 원문의 75/32/0을 NS-112로 정정). 사용 컬럼 표는 매핑 ID가 입력 순서로 매겨져 바뀔 수 있으므로 UK (`TABLE_NM`, `COLUMN_NM`)로 찾고 그룹 ID는 그대로 둔다. `DCT_` 식별 코드와 ID는 그대로다.
- **정책 키와 후속 보류 (NS-103).** 정책 키 6개는 따로 검토한다(`SHIP_DUE_APPROACHING_HOURS`는 출고 기한 앞 `SHIP` 규칙에 맞아 유지 방향). 클레임 철회 계열, 회수 운송장 상태, 3차 업무 참조 유형 한글명, 고객 취소·청약철회 환불 사유 범위는 후속 차수에서 본다.
- **1차 정책 키 이름 (NS-104~NS-106).** 정책 키 116개 중 영문 키 29개, 한글명 46개, 설명 29개를 바꾼다(코드 ID 그대로). NS-103에서 보류한 6개는 변경 5개, 유지 1개(`SHIP_DUE_APPROACHING_HOURS`)로 닫았다. 예: `FREE_SHIPPING_THRESHOLD` → `FREE_DELIVERY_THRESHOLD`, `LOGIN_FAIL_LIMIT` → `AUTHENTICATION_FAILURE_LIMIT`, 보관 기간 9개 `_RETENTION` → `_RETENTION_PERIOD`.
- **정책 키 불일치 후속 검토 (NS-108, NS-109).** 결제 수단별 결제 기한을 코드가 읽지 않음, 미사용 정책 키 18개, 단위 COUNT·PIECE, 허용 범위 누락, 미사용 키의 이름 검사 누락은 별도 검토 후보다. 실제로 키를 바꿀 때는 정책값 원본, `util/policy_range.py`, 시드 V18~V25, `PolicyKey`, 프로시저 V14·V15·V17·V26, 시험을 함께 고친다.

### 기존 결정과의 관계

- 영문 `WITHDRAW`는 1차 이름에서 세 뜻으로 쓰인다: 회원 탈퇴(`MBR_MEMBER.WITHDRAWN_AT`, 회원 상태 `WITHDRAWN`), 반영 전 철회(가격 이력·가격 변경 요청의 `WITHDRAWN_AT`), 청약철회(`WITHDRAWAL_RESTRICTION_CD`, `CUSTOMER_WITHDRAWAL_*`). 1차 물리명은 그대로 두고, 2차 이후 새 칸은 철회를 `REVOKE`, 청약철회를 `CONSUMER_WITHDRAWAL`로 짓는다(회원 탈퇴만 `WITHDRAW`, 2026-12-19 회원 C-307 A). [보완, NS-26] 철회 단어는 문법에 따라 `REVOKE`/`REVOCATION`/`REVOKED`로 나눈다. [보완, NS-3] 예치금 출금은 `PAYOUT`을 쓴다. [변경, NS-53·NS-61] 상품 1차의 가격 철회와 청약철회 제한, 주문 1차의 청약철회 제한은 새 이름으로 확정했다(2026-12-21 반영).
- 같은 뜻은 한 이름으로 쓴다 (2026-12-19 1차 8건을 맞춤, 상품 PC-362 A 경위): 관리자 FK는 관리자 PK와 같은 `…_ADMIN_USER_ID`, 취소·반품 수량은 `CANCELED_QTY`·`RETURNED_QTY`, 적용 기간은 `APPLY_START_AT`·`APPLY_END_AT`, 상태 변경 사유는 `STATUS_CHANGE_REASON_CD`, 이력의 원인 칸은 `SOURCE_` 접두, 가입 채널은 `JOIN_CHANNEL_CD`, 처리 일시·관리자는 `PROCESSED_*`. [변경, NS-20] 이 가운데 처리 관리자의 표준 이름은 `PROCESSED_BY_ADMIN_USER_ID`로 바뀌었다(재고 예외는 NS-73으로 확정, 지금 물리명은 그대로). 나머지는 유지한다.
- 분류어는 선행결정 3과 C-76의 23개에서 24개가 되었고(NS-9), `_VER`·`_NO`·`_VAL`·`_CNT`·`_CN`·`_DESC`·`_RT`의 뜻을 다시 정했다(NS-10~NS-16). 배송 DC-70의 "`_BY`는 분류어가 아니다"는 감사 컬럼에 한해 바뀌었다.
- 행 버전의 표준 이름은 `ROW_VER`다(NS-11). 상품 PC-30 등의 `ROW_VERSION_NO`는 기능이 같고 이름 표준만 바뀌었다.
- 결정별 관계 전체는 명명규칙 결정 기록 2장에 있다. 기존 결정 기록의 원문은 고치지 않았다.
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
| `CREATED_BY` | `VARCHAR(100)` | 생성 행위자 식별 값 (NS-93) |
| `CREATED_AT` | `DATETIME(6)` 기본값 `CURRENT_TIMESTAMP(6)` | 생성 시각 |
| `UPDATED_BY_TYPE_CD` | `VARCHAR(20)` | 수정 행위자 유형 |
| `UPDATED_BY` | `VARCHAR(100)` | 최종 수정 행위자 식별 값 (NS-93) |
| `UPDATED_AT` | `DATETIME(6)` | 수정 시각 |

- 논리 삭제 테이블은 `DELETED_BY_TYPE_CD`, `DELETED_BY`, `DELETED_AT`을 추가한다.
- 행위자 유형: `MEMBER`, `ADMIN`, `SYSTEM`, `BATCH`, `EXTERNAL`, `GUEST`. 모든 테이블에 유형 CHECK를 건다.
- 식별 값(NS-93, `DELETED_BY`는 "삭제 행위자 식별 값"): 회원·관리자 ID, 처리 이름, 배치 작업 코드, 업체 코드(`EXTERNAL`), 비회원 주문번호(`GUEST`). ID가 아닌 값도 들어가므로 "식별자"가 아니라 "식별 값"이라 부른다.
- 회원 가입은 INSERT 때 `CREATED_BY`에 임시 값을 넣고 같은 트랜잭션에서 새 `MEMBER_ID`로 바꾼다 (MY-1 A). 수정 감사 칸 3개(`UPDATED_*`)는 처음 만들 때 NULL이고 가입도 예외가 아니다 (최초 수정 전에는 NULL). MY-1 반영 요약에 `UPDATED_BY`도 채운다고 적은 것은 문서 오류다 (NS-94). 관리자 대리 작업은 실제 작업자를 기록한다.
- **탈퇴한 회원의 AI 기록 (예외, 구현 IM-1026).** 회원 탈퇴가 확정되면 `SYS_AI_CONVERSATION`, `SYS_AI_RUN`, `SYS_AI_MODEL_CALL`, `SYS_AI_TOOL_CALL`의 `CREATED_BY`·`UPDATED_BY`에 있던 그 회원의 번호를 고정 글자 `WITHDRAWN`으로 바꾼다.
- **탈퇴한 회원의 상품평 (위 예외를 넓힘, 리뷰 PM-426 A, 2026-12-25).** 리뷰, 작성 당시 사본, 노출 제한, 미디어와 그 리뷰의 상태 이력에서 만든 사람·고친 사람 칸의 그 회원 번호를 같은 `WITHDRAWN`으로 바꾼다. 비식별화 일시는 탈퇴 시각이 아니라 그날 0시로 적는다. 그 밖의 테이블은 지금처럼 회원 번호를 둔다.
  - 뜻: 탈퇴해 번호를 지운 회원. 행위자 유형은 `MEMBER` 그대로다. 여러 회원이 같은 값을 가지므로 이 값으로 회원 수를 세지 않는다. 새 행의 행위자로 쓰지 않는다.
  - 이 처리에서는 수정 시각(`UPDATED_AT`)을 바꾸지 않는다(시각을 맞춰 보면 회원이 다시 이어지므로). 같은 까닭으로 파기 일시와 연결 끊은 일시에는 탈퇴 시각이 아니라 그날 0시를 넣는다. 진행 중이던 실행과 열린 대화를 닫을 때 끝난 일시에는 그 행의 만료 일시를 넣는다.
  - 남는 한계: 그날 탈퇴한 회원이 한 명뿐이면 날짜로 짐작할 수 있다. 백업과 binlog에는 30일 동안 원래 값이 남는다.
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
- 개인정보 없는 논리 삭제 행은 1년 뒤 물리 삭제한다. 재사용 금지 값은 지우기 전에 `SYS_RETIRED_KEY`로 옮긴다(NS-43, 옛 이름 `SYS_RESERVED_KEY`, 2026-12-21 반영).
- 자식이 있는 부모는 삭제할 수 없고 `USE_YN`으로 사용 중지만 한다.
- UNIQUE: 재사용 금지 값(주문번호, 업무 코드 등)은 일반 UK. 이메일·휴대폰은 탈퇴 확정 시 HMAC 해시를 NULL로 바꾸고 일반 UNIQUE를 유지한다.
- 상태 이력: 대량 도메인(주문·클레임 후보)은 전용 이력 테이블, 나머지는 `SYS_STATUS_HIST`.
- 범용 테이블(`SYS_STATUS_HIST`, `SYS_PII_ARCHIVE`)은 대상 행을 테이블 물리명 + 행 ID 값으로 가리키고 FK를 걸지 않는다 (상태 이력 SY-1 B, 분리 보관 SY-13 A). 대상 행이 있는지는 저장할 때 앱이 확인하고 매일 검증이 다시 본다. 처음 결정(선행 6-6 C)은 "대상별 FK 컬럼 + 정확히 하나만 채우는 CHECK"였고 2026-12-05 SY-1 B에서 바뀌었다.

## 7. 금액·통화 [확정]

- 원화 `_AMT`는 `DECIMAL(15,0)`이다 (MY-2 A).
- 외화(생산·소싱만)는 `DECIMAL(18,4)`에 통화 코드와 환율 컬럼을 함께 둔다.
- 예외: AI 비용·단가 칸만 달러 `DECIMAL(12,6)`에 통화 코드를 함께 두고 환율 컬럼은 두지 않는다. 다른 금액 규칙은 그대로다 (AI-88 A, 2026-12-24).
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

- 행 단위 파기 테이블에 공통 컬럼 4개를 둔다: `PII_RETENTION_REASON_CD`, `PII_RETENTION_BASE_DT`(개인정보 보유 기산일), `PII_RETENTION_END_DT`(개인정보 보유 만료일), `PII_PURGED_AT`(개인정보 파기 완료 일시). 물리명 4개는 그대로 확정했다 (NS-92·NS-93, 정의서·렌더러의 "이름 후보" 표시 제거는 전체 명명규칙 반영 때).
- 보유 기간은 `SYS_CODE`에 두고, 법정 보유 코드는 도메인마다 추가한다.
- 파기는 NULL 처리가 기본이다. 파기 대상 컬럼은 NULL 허용, 필수 여부는 애플리케이션에서 검증한다.
- 파기 실행: 이벤트 즉시 + 일 배치. 보유 만료일은 보유 기간의 마지막 날이고, 만료일을 직접 기준으로 쓰는 경우 다음 날부터 파기 대상이다(`PII_RETENTION_END_DT < CURDATE()`). 실제 파기 기준과 방식은 테이블별 확정 정책을 따른다: 주문 처리 기록·결제·결제 환불은 주문 상세 기준, 비주문 출고는 종결 기준, 분리 보관은 행 삭제. 보유 만료일과 실제 파기 완료 일시(`PII_PURGED_AT`)는 다르다 (NS-94).
- 백업 보관 기간: 30일.

## 10. 배치·대량 삭제 [확정]

- MySQL Event Scheduler + 저장 프로시저: 파기, 만료 행 정리, 파티션 제거, 집계 (MY-12 A, Oracle 때는 스케줄러 + PL/SQL).
- 애플리케이션 배치: 복호화가 필요한 알림 발송, 외부 대사(택배사, PG).
- 실행 이력은 `SYS_BATCH_RUN`에 두고, 애플리케이션 배치의 잠금은 작업 행 `SYS_BATCH_JOB`의 잠금 컬럼 3개로 한다 (옛 `BAT`, 지금은 운영 기반 묶음). 처음 결정(선행 11-2)은 잠금 테이블을 따로 두는 것이었고 2026-12-05 BT-3 A에서 바뀌었다.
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
  - 검색어 로그(3차)는 월 단위 파티션이고 기록한 달의 말일부터 1년이 지나면 지운다 (SY-23 A, SY-43 A). 처음 결정(선행 12-2)의 일 단위에서 바뀌었다.
  - 알림 발송 `SYS_NOTIFICATION_SEND`에는 파티션이 없고, 보관 기한이 지난 행을 매일 DELETE한다 (NT-3 B). 처음 결정(선행 13-4)의 월 단위 파티션에서 바뀌었다.
- 모든 FK 컬럼에 인덱스를 만든다. InnoDB는 FK 컬럼에 인덱스가 없으면 자동으로 만든다. 정의서에는 이름을 붙여 적는다.
- 복합 인덱스는 동등 조건 → 범위 조건 순서로 만든다.

## 12. 마이그레이션

- DDL은 Flyway로 관리한다. 파일은 `db/migration/`에 둔다 (IM-1 A). 테이블은 도메인별 파일로 FK 순서대로 만들고, 뒤 도메인을 가리키는 FK만 모은 파일(`V12__cross_fk.sql`)이 마지막에 건다 (IM-4 A). 2026-12-05까지는 미확정이었다.
- 데이터 접근은 MyBatis다. JPA는 쓰지 않는다 (IM-3 A, 2026-12-05. 그전에는 "백엔드 개발 때 정한다"였다).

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
| 명명 표준 (2026-12-20) | 표준 단어, 분류어, 허용 약어, 행위자 FK, 기한·기간 단어, 값의 시점, 사본, 여러 행 유형 테이블의 컬럼, 분류 단어, 논리명, 공통코드 코드 이름 변경, 이름을 바꿀 때 확인할 곳, 주문 이미지 보존, 원래 값과 원본, 환불 사유 두 가지, 문자 정렬 예외 (NS-1~NS-72, CM-57) |
| 주문 도메인 추가 (2026-11-25) | GLOBAL 인덱스(Oracle 전용, MySQL에는 없음), 함수 기반 인덱스(MySQL 함수 인덱스), 가상 컬럼(MySQL 생성 컬럼), 파티션 제거 |
