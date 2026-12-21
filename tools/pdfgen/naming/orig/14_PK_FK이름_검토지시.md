회원·상품 도메인에서 확정한 테이블명 변경(NS-28, NS-30)에 따른 PK 및 FK 컬럼명을 검토해 줘.

## 1. PK 추천안

| 확정 테이블명 | 현재 PK | 추천 PK |
|---|---|---|
| MBR_EXTERNAL_IDENTITY_LOG | EXTERNAL_AUTHENTICATION_LOG_ID | EXTERNAL_IDENTITY_LOG_ID |
| PRD_PRICE_APPLY_END_CHANGE | PRICE_END_CHANGE_ID | PRICE_APPLY_END_CHANGE_ID |
| PRD_STYLE_DISPLAY_CONTENT_HIST | DISPLAY_CONTENT_HIST_ID | STYLE_DISPLAY_CONTENT_HIST_ID |
| PRD_SKU_SALES_DAILY_STAT | SALES_DT, SKU_ID | 유지 |

## 2. 검토 기준

- 공통 명명 정책의 PK `{엔티티}_ID` 규칙 적용
- 해당 PK를 참조하는 전 차수 FK 컬럼명 전수 확인
- 일반 FK와 역할을 나타내는 FK의 명명 구분
- 같은 이름이나 의미를 가진 다른 컬럼과의 충돌 여부 확인
- 변경에 따른 제약조건·인덱스 이름의 64자 제한 확인
- 복합 PK는 기존 구성 및 순서 유지

## 3. 결과 보고

- PK별 현재 이름, 최종 추천 이름, 추천 근거
- 연계 변경이 필요한 FK 컬럼의 소속 테이블, 현재 이름, 추천 이름
- 변경에 따른 명명 충돌 여부
- 내 추천안보다 적절한 대안이 있다면 구체적인 근거와 최종 추천안 제시

## 4. 작업 제한

이번 검토는 확정된 테이블명 변경에 직접적으로 연계되는 PK·FK 명칭에 한정한다.

실제 테이블명, 컬럼명, 제약조건, 인덱스, 설계 구조, PDF, ERD, DDL, DB, 소스코드 및 결정 기록은 수정하지 않는다. 커밋과 푸시도 하지 않는다.

검토 결과와 추천안만 보고하고 사용자 승인을 기다린다.
