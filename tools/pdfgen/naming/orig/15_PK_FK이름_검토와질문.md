주신 PK 추천안 4개는 **모두 그대로 추천**합니다. 여기에 함께 바꿔야 할 참조 컬럼이 **5개** 있습니다. 그중 주문 처리 기록의 컬럼 하나만 이름을 골라 주시면 됩니다. 파일은 고치지 않았습니다.

기준은 origin/main `88829a7c`이고, 1~4차 255개 테이블의 컬럼을 모두 확인했습니다.

## 1. PK

| 확정 테이블 | 현재 PK | 최종 추천 | 근거 |
|---|---|---|---|
| `MBR_EXTERNAL_IDENTITY_LOG` | `EXTERNAL_AUTHENTICATION_LOG_ID` (+ `OCCURRED_AT`) | `EXTERNAL_IDENTITY_LOG_ID` (+ `OCCURRED_AT`) | PK `{엔티티}_ID` 규칙 |
| `PRD_PRICE_APPLY_END_CHANGE` | `PRICE_END_CHANGE_ID` | `PRICE_APPLY_END_CHANGE_ID` | 같음 |
| `PRD_STYLE_DISPLAY_CONTENT_HIST` | `DISPLAY_CONTENT_HIST_ID` | `STYLE_DISPLAY_CONTENT_HIST_ID` | 같음. 전시 콘텐츠 ID와의 혼동도 없어짐 |
| `PRD_SKU_SALES_DAILY_STAT` | `SALES_DT`, `SKU_ID` | 유지 | 날짜와 SKU로 된 PK라 테이블명과 무관 |

회원 로그의 PK는 표에 하나만 적어 주셨지만 실제로는 **복합 PK**입니다. `OCCURRED_AT`은 월 파티션 키라 이름과 순서를 그대로 둡니다.

## 2. 함께 바꿀 참조 컬럼 5개

| # | 소속 테이블 | 현재 이름 | 추천 이름 | 구분 |
|---|---|---|---|---|
| 1 | `PRD_PRICE_APPLY_END_CHANGE` (자기 참조) | `RETRY_OF_PRICE_END_CHANGE_ID` | `RETRY_OF_PRICE_APPLY_END_CHANGE_ID` | 역할 FK |
| 2 | `PRD_STYLE_DISPLAY_CONTENT_HIST` (자기 참조) | `REPLACED_BY_DISPLAY_CONTENT_HIST_ID` | `REPLACED_BY_STYLE_DISPLAY_CONTENT_HIST_ID` | 역할 FK |
| 3 | `PRD_STYLE_DISPLAY_CONTENT_HIST` (자기 참조) | `RESTORED_FROM_DISPLAY_CONTENT_HIST_ID` | `RESTORED_FROM_STYLE_DISPLAY_CONTENT_HIST_ID` | 역할, FK 제약 없음 |
| 4 | `ORD_ORDER_ITEM` | `DISPLAY_CONTENT_HIST_ID` | `STYLE_DISPLAY_CONTENT_HIST_ID` | 일반, FK 제약 없음 |
| 5 | `ORD_ORDER_RECORD` | `IDENTITY_VERIFICATION_LOG_ID` | **`EXTERNAL_IDENTITY_LOG_ID`** (아래 질문) | 일반, FK 제약 없음 |

- 3~5번은 DB에 FK 제약이 없고 값만 저장하는 컬럼입니다. DDL의 FK만 찾으면 빠지므로, 실제로 바꿀 때 주의해야 합니다.
- 1~3번의 앞말은 그대로 둡니다. "재요청의 원래 행", "교체한 다음 행", "되살린 원래 행"이라는 관계를 나타내고, `RERUN_OF_BATCH_RUN_ID` 같은 다른 테이블도 같은 방식입니다.
- 4번은 같은 테이블의 `DISPLAY_CONTENT_ID`(전시 스냅·코디)와 본체·이력 관계처럼 보이던 문제가 이 변경으로 풀립니다.
- 2차 이후 테이블에서 이 PK들을 참조하는 컬럼은 없습니다.

### 질문. `ORD_ORDER_RECORD.IDENTITY_VERIFICATION_LOG_ID`를 어떻게 할까요?

배송지 변경 등을 휴대폰 본인인증으로 확인했을 때, 그 인증 기록을 가리키는 컬럼입니다. 지금 이름은 본인인증 로그와 소셜 로그를 합치기 **전의 옛 테이블 이름**입니다.

| 안 | 이름 | 장점 | 단점 |
|---|---|---|---|
| A | `IDENTITY_VERIFICATION_LOG_ID` (유지) | 본인인증 행만 가리킨다는 뜻이 보임 | 없는 테이블을 가리키는 이름이고 FK 규칙과 어긋남 |
| **B** | `EXTERNAL_IDENTITY_LOG_ID` | PK와 이름이 같고, 바로 옆 `VERIFICATION_CODE_ID`와 방식이 같음 | 본인인증 행이라는 점은 논리명으로 알려야 함 |
| C | `SOURCE_EXTERNAL_IDENTITY_LOG_ID` | 근거 행이라는 역할이 드러남 | 참조가 하나뿐이라 구분할 대상이 없고, `VERIFICATION_CODE_ID`와 방식이 달라짐 |

**최종 추천: B.** 논리명은 지금의 "근거 본인인증 로그 식별 번호"를 유지합니다. 본인인증일 때만 값이 있다는 조건은 이미 CHECK가 지킵니다.

## 3. 이름 충돌
- **새 PK 이름 3개:** 전 차수에 같은 이름의 컬럼이 없습니다.
- **비슷하지만 바꾸지 않는 컬럼:** `PRD_PRICE_HIST.APPLY_END_CHANGE_REQUEST_ID`는 종료 변경 행이 아니라 가격 변경 **요청**(`PRD_PRICE_CHANGE_REQUEST`)을 가리킵니다.
- **컬럼 검토 때 볼 후보:** `EXTERNAL_AUTHENTICATION_TYPE_CD`, `END_CHANGE_TYPE_CD`, `BEFORE_END_CHANGE_REQUEST_ID` 등은 옛 테이블 용어가 남아 있지만, 이번 PK를 참조하지 않아 범위에서 뺐습니다.

## 4. 64자 제한
테이블명과 컬럼명을 함께 바꾸면 제약·인덱스 이름 **5개**가 64자를 넘습니다.

| 이름 | 바꾼 뒤 길이 | 기존 약어 사전으로 |
|---|---|---|
| 가격 종료 변경 UK (요청, 가격 이력) | 67자 | 56자로 해결 |
| 표시 내용 이력 `REPLACED_BY…` FK와 IX (2개) | 75자 | **해결 안 됨** (73자) |
| 표시 내용 이력 버전 UK 2개 | 66자 | **해결 안 됨** (이미 약어를 쓴 이름) |

`RETRY_OF…`의 FK와 인덱스는 정확히 64자라 통과합니다.

**앞서 드린 설명을 바로잡습니다.** 테이블명 검토 때 "기존 약어 규칙으로 줄일 수 있다"고 했고 NS-30 기록에도 그렇게 적었는데, 실제로 돌려 보니 4개는 안 됩니다. 약어 사전에 두 항목을 더해야 합니다.

- `STYLE_DISPLAY_CONTENT_HIST_ID` → `SDCH_ID` (새로 추가, 2개 해결)
- `DISPLAY_CONTENT_TYPE_CD` → `DCT` (지금 `DCT_CD`에서 3자 줄임, 63자가 되어 2개 해결)

이 약어는 제약·인덱스 이름에만 쓰고 컬럼 이름에는 쓰지 않으므로, 컬럼명 추천은 그대로입니다.

## 최종 추천
PK 3개 변경·1개 유지, 참조 컬럼 5개 변경입니다.

5번 컬럼의 안을 골라 주세요. 추천대로면 **`b`**라고 답하시면 됩니다. 그러면 나머지 PK·참조 컬럼 이름과 약어 2개, NS-30 기록의 약어 설명 수정까지 함께 승인하신 것으로 받겠습니다. 문서 반영은 따로 지시하실 때 하겠습니다.
