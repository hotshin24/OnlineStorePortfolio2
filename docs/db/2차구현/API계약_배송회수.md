# 배송 회수 관리자 API 계약 (16번, 2026-12-25)

**1~4묶음은 서버 코드가 있고(컴파일 통과) DB 시험 전이다.** 바뀌면 이 파일의 끝 "바뀐 것"에 적고 21·22·23번에 알린다. 칸 이름은 대기-38 A로 확정된 이름이다.

## 공통

- 조회 응답은 1차 관리자 조회처럼 **DB 칸 이름 대문자** 그대로다. 요청 본문과 처리 응답은 1차처럼 camelCase다.
- 권한: 메뉴 `DLV_SHIPMENT`, 조회 `READ`, 처리 `WRITE`. 도착 창고(`WAREHOUSE_ID`)가 담당 범위여야 한다. 목록은 범위 밖을 빼고, 하나를 부르면 403 `ADMIN_SCOPE_DENIED`.
- 처리 요청의 `rowVersion`은 화면이 본 그 행의 `ROW_VER`이다. 다르면 409 `ROW_VERSION_CONFLICT`. 처리는 모두 작업 로그에 남는다.
- 날짜는 `yyyy-MM-dd`, 일시는 `yyyy-MM-ddTHH:mm:ss`.
- 목록, 건수, 송장번호 조회에는 개인정보가 없어 열람 사유를 받지 않는다. 상세는 가린 이름과 휴대폰이 있어 1차처럼 머리글 `X-Access-Reason`이 필요하다.

## 1. 목록, 건수, 송장번호

`GET /api/admin/pickup-requests?status=&reason=&warehouseId=&claimNo=&orderNo=&from=&to=&openOnly=true&manualOpen=true&overdue=true&countWaiting=true&resultPending=true&page=1&size=50` (size 최대 100, 조건은 모두 선택, 목표일 이른 순. from·to는 요청 일자)

```json
{"page":1,"size":50,"totalCnt":1,"items":[{
  "PICKUP_REQUEST_ID":12,"CLAIM_NO":"C20261209-104233","ORDER_NO":"20261201-7H3KQ2","PICKUP_REASON_CD":"RETURN_PICKUP",
  "PICKUP_REQUEST_STATUS_CD":"PICKUP_BOOKED","RESULT_PENDING_YN":"N","WAREHOUSE_ID":1,"REQUESTED_AT":"2026-12-09T10:00:00",
  "INTERNAL_PICKUP_TARGET_DT":"2026-12-10","OVERDUE_YN":"N","FIRST_BOX_ARRIVED_AT":null,"LAST_BOX_ARRIVED_AT":null,
  "PICKUP_RETRY_CNT":0,"PICKUP_MANUAL_CHECK_REASON_CD":null,"ITEM_NM":"울 니트","ITEM_CNT":2,
  "REQUEST_QTY":3,"ARRIVED_QTY":0,"BOX_CNT":1,"ARRIVED_BOX_CNT":0,"COUNT_WAITING_BOX_CNT":0,"ROW_VER":2}]}
```

`GET /api/admin/pickup-requests/counts` → `{"PICKUP_READY":3,"PICKUP_BOOKED":5,"PICKUP_FAILED":1,"ARRIVAL_CHECKING":2,"RESULT_PENDING":0,"COUNT_WAITING":2,"MANUAL_OPEN":1,"OVERDUE":1}` (담당 창고만)

`GET /api/admin/pickup-waybills/by-tracking-no?trackingNo=` (붙임표와 빈칸은 서버가 뺌)

```json
{"KIND":"PICKUP","PICKUP_WAYBILL_ID":31,"PICKUP_ID":20,"TRACKING_NO":"680000000012","PICKUP_WAYBILL_STATUS_CD":"DELIVERED",
 "REQUESTS":[{"PICKUP_REQUEST_ID":12,"PICKUP_REQUEST_STATUS_CD":"ARRIVAL_CHECKING","NEXT_ACTION_CD":"COUNT"}]}
```
출고 송장이면 `{"KIND":"SHIPMENT","SHIPMENT_REQUEST_IDS":[43]}`(담당 창고가 아니면 빈 목록). 없으면 404 `PICKUP_NOT_FOUND`.
`NEXT_ACTION_CD`: `COUNT` 세기, `ARRIVAL` 도착 입력 먼저, `RESTORE` 취소된 송장이지만 요청이 살아 있음(되살리는 처리는 다음 묶음), `CUSTOMER_PROPERTY` 요청이 끝나 새 반품이나 반송으로, `VIEW` 할 일 없음.

## 2. 상세

`GET /api/admin/pickup-requests/{id}` (머리글 `X-Access-Reason`)

```json
{"request":{"PICKUP_REQUEST_ID":12,"CLAIM_NO":"C20261209-104233","ORDER_NO":"20261201-7H3KQ2","PICKUP_REQUEST_STATUS_CD":"ARRIVAL_CHECKING",
   "WAREHOUSE_ID":1,"INTERNAL_PICKUP_TARGET_DT":"2026-12-10","DESIRED_PICKUP_DT":null,"FIRST_BOX_ARRIVED_AT":"2026-12-12T10:00:00","LAST_BOX_ARRIVED_AT":"2026-12-12T10:00:00",
   "SENDER_NM":"김*지","SENDER_MOBILE_PHONE_NUMBER":"010-****-1234","POSTAL_CODE_VAL":"06236","ROAD_ADDR":"서울 강남구 테헤란로 1","PICKUP_PLACE_CD":"DOOR",
   "CURRENT_PICKUP_ID":20,"PICKUP_RETRY_CNT":0,"LAST_PICKUP_FAILURE_REASON_CD":null,"PICKUP_MANUAL_CHECK_REASON_CD":null,"ROW_VER":4},
 "items":[{"PICKUP_REQUEST_ITEM_ID":21,"ORDER_ITEM_ID":88,"ITEM_NM":"울 니트","COLOR_NM":"Black","SIZE_NM":"M","PICKUP_REQUEST_ITEM_STATUS_CD":"IN_PROGRESS",
   "REQUEST_QTY":3,"CANCELED_QTY":0,"BOOKED_QTY":3,"PICKED_UP_QTY":3,"ARRIVED_QTY":2,"NOT_ARRIVED_QTY":0,"EXCESS_ARRIVED_QTY":0,"COURIER_LOST_QTY":0,"COURIER_DAMAGED_QTY":0,
   "EXCESS_HANDLING_CD":null,"BOOKABLE_QTY":0,"CANCELABLE_QTY":0,"ROW_VER":3}],
 "pickups":[{"PICKUP_ID":20,"PICKUP_STATUS_CD":"DELIVERED","PICKUP_BOOKED_AT":"2026-12-10T09:00:00","COURIER_BOOKING_NO":"B680000000001","SCHEDULED_VISIT_DT":"2026-12-11",
   "PICKUP_FAILURE_REASON_CD":null,"PICKUP_CANCEL_REASON_CD":null,"MERGED_REQUEST_IDS":[12],"ROW_VER":3}],
 "boxes":[{"PICKUP_WAYBILL_ID":31,"PICKUP_ID":20,"TRACKING_NO":"680000000012","BOX_SIZE_CD":"MEDIUM","PICKUP_WAYBILL_STATUS_CD":"DELIVERED","PICKED_UP_AT":"2026-12-11T14:00:00",
   "EXPECTED_DELIVERY_DT":"2026-12-13","DELIVERED_AT":"2026-12-12T10:00:00","PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD":null,"ROW_VER":4,
   "lines":[{"PICKUP_REQUEST_ITEM_ID":21,"BOOKED_QTY":3,"COUNTED_QTY":2,"COUNT_METHOD_CD":"BARCODE_SCAN","COUNTED_AT":"2026-12-12T11:00:00","SHORTAGE_QTY":1,"EXCESS_QTY":0,
     "COURIER_LOST_QTY":0,"NOT_PACKED_QTY":0,"OTHER_BOX_QTY":0,"COURIER_DAMAGED_QTY":0,"DIFFERENCE_RESOLVED_AT":null,
     "PREVIOUS_COUNTED_QTY":null,"COUNT_CORRECTED_AT":null,"COUNT_CORRECTED_BY_ADMIN_USER_NM":null,"COUNT_CORRECTION_REASON_CN":null,"ROW_VER":1}],
   "events":[{"EVENT_OCCURRED_AT":"2026-12-12T10:00:00","COURIER_EVENT_NM":"도착","PICKUP_WAYBILL_STATUS_CD":"DELIVERED","STATUS_DECISION_CD":"APPLIED","LOCATION_NM":"이천"}]}],
 "history":[{"CHANGED_AT":"2026-12-10T09:00:00","HISTORY_EVENT_TYPE_CD":"PICKUP_LINKED","BEFORE_STATUS_CD":"PICKUP_READY","AFTER_STATUS_CD":"PICKUP_READY",
   "PICKUP_STATUS_CHANGE_REASON_CD":"PICKUP_LINKED","CHANGE_REASON_CN":null,"SOURCE_PICKUP_ID":20}],
 "actions":{"RESEND":"확인할 접수 결과가 없습니다.","NOT_BOOKED":"확인할 접수 결과가 없습니다.","BOOK":"이미 접수했습니다.","CHANGE_SENDER":"접수를 취소한 뒤 바꿀 수 있습니다.","CANCEL_BOOKING":"기사가 가져간 박스가 있습니다.","CANCEL":"기사가 가져간 박스가 있습니다.","CHECK_RESULT":"확인할 접수 결과가 없습니다."}}
```
`actions`의 값이 `null`이면 지금 할 수 있고, 글이 있으면 막힌 까닭이다. **값이 null이어도 칸은 꼭 보낸다.** 다른 칸은 빠져 있으면 null이다. 상자의 세기·정정·차이 확정은 `boxes[].actions`(`ARRIVAL`, `COUNT`, `CONFIRM_LOSS`, `REFRESH_TRACKING`)와 `lines[].actions`(`CORRECT`, `RESOLVE`)에 같은 모양으로 있다. 상품의 초과 처리는 `items[].actions.HANDLE_EXCESS`.

## 3. 도착과 세기 (모두 성공하면 200과 다시 계산한 상태)

처리 응답: `{"pickupRequestIds":[12],"pickupId":20,"pickupStatusCd":"DELIVERED","requests":[{"pickupRequestId":12,"statusCd":"PICKUP_COMPLETED"}]}`

| 하는 일 | 경로 | 본문 |
|---|---|---|
| 박스 도착 입력 | `POST /api/admin/pickup-waybills/{id}/arrival` | `{"arrivedAt":"2026-12-12T10:00:00","basis":"창고에서 직접 받음","rowVersion":2}` |
| 수량 세기 (박스의 모든 줄을 한 번에) | `POST …/{id}/count` | `{"methodCd":"BARCODE_SCAN","lines":[{"pickupRequestItemId":21,"countedQty":2,"damagedQty":0}],"rowVersion":3}` |
| 센 수량 정정 | `POST …/{id}/items/{itemId}/count-correction` | `{"countedQty":3,"reason":"한 벌을 빠뜨림","rowVersion":1}` |
| 부족 원인 나누기 | `POST …/{id}/items/{itemId}/difference` | `{"courierLostQty":0,"notPackedQty":1,"otherBoxQty":0,"reason":null,"rowVersion":1}` (합 = 부족 수량. 철회한 상품이면 판단 근거 `reason` 필수) |
| 분실된 박스 확정 | `POST …/{id}/loss-confirmation` | `{"rowVersion":3}` |
| 초과 상품 처리 | `POST /api/admin/pickup-request-items/{id}/excess-handling` | `{"handlingCd":"RETURN_TO_CUSTOMER","rowVersion":3}` 또는 `REGISTER_NEW_RETURN` |

세기의 `rowVersion`은 박스, 정정과 원인은 줄, 초과 처리는 요청 상품의 `ROW_VER`이다.

## 4. 요청, 접수, 취소

| 하는 일 | 경로 | 본문 |
|---|---|---|
| 회수 요청 만들기 (승인된 반품 신청) | `POST /api/admin/pickup-requests` 201 | `{"claimNo":"C20261209-104233","desiredPickupDt":null,"requestNote":null}` 회수지는 주문의 배송지를 복사. 목표 접수일은 서버가 계산한다(DC-54 A). 신청 다음 영업일(DC-272 A). 회사 안의 목표라 고객 화면과 알림에는 쓰지 않는다. 공통코드 값(V57)이 없으면 409 `PICKUP_NOT_DECIDED`. 응답 `{"pickupRequestId":12}` |
| 회수지 변경 | `PUT …/pickup-requests/{id}/sender` | `{"name":"","mobilePhone":"","postalCode":"","roadAddress":"","lotNumberAddress":null,"legalDongCd":null,"detailAddress":"","placeCd":"DOOR","requestNote":null,"rowVersion":0}` |
| 택배 접수 | `POST /api/admin/pickups` 201 | `{"pickupRequestIds":[12],"boxes":[{"boxSizeCd":"MEDIUM","lines":[{"pickupRequestItemId":21,"qty":3}]}]}` |
| 접수 결과 다시 확인 | `POST …/pickups/{id}/result-check` | 없음. 택배사 답에 박스 구성이 없으면 409 `PICKUP_BOXES_REQUIRED`이고, 그때만 `{"boxes":[…]}`를 넣어 다시 보냄 |
| 같은 접수 다시 보내기 (택배사에 없다고 확인된 뒤) | `POST …/pickups/{id}/resend` | `{"boxes":[…]}` |
| 택배사에 접수되지 않음으로 닫기 | `POST …/pickups/{id}/not-booked` | `{"reasonDesc":"전화로 확인"}` |
| 접수 취소 (집화 전. 요청은 접수 대기로) | `POST …/pickups/{id}/cancel` | `{"reasonCd":"ADDRESS_CHANGED","reasonDesc":"회수지 변경"}` |
| 회수 요청 취소 | `POST …/pickup-requests/{id}/cancel` | `{"reasonCd":"CUSTOMER_SEND","reasonDesc":"고객이 직접 보내기로","rowVersion":2}` |
| 박스 무게 | `POST …/pickup-waybills/{id}/weight` | `{"weightGram":700,"rowVersion":3}` 도착한 박스만. 회수 단가를 골라 운임을 함께 적는다. 상세의 박스에 `WEIGHT_GRAM_VAL`, `DECLARED_VALUE_AMT`, `BASE_FREIGHT_AMT`, `SURCHARGE_FREIGHT_AMT`, `FREIGHT_BEARER_CD`(CUSTOMER, COMPANY, MIXED)와 단추 `WEIGHT`를 더했다 |
| 예외 처리 완료 | `POST …/pickup-requests/{id}/manual-check/resolve`, `POST …/pickup-waybills/{id}/manual-check/resolve` | `{"seenReasonCd":"OTHER","reasonDesc":"고객과 통화함","rowVersion":3}` 상태와 수량은 그대로. 상세의 단추 이름 `RESOLVE_CHECK` |
| 가림 해제 | `POST …/pickup-requests/{id}/unmask` | `{"groups":["SENDER_CONTACT","PICKUP_ADDRESS","PICKUP_REQUEST_NOTE"]}` 권한 (`DLV_SHIPMENT`, `PII_UNMASK`), 열람 사유 필수. 고른 항목만 상세와 같은 칸 이름으로 준다. 파기되었으면 null |
| 추적 다시 읽기 | `POST …/pickup-waybills/{id}/tracking-refresh` | 없음 |

접수 응답: `{"pickupId":20,"resultPending":false,"courierBookingNo":"B68…","scheduledVisitDt":"2026-12-11","trackingNos":["68…"]}`. 택배사 답을 받지 못하면 `resultPending: true`이고 201이다. 이때 다시 접수하면 409.

## 오류

| 코드 | HTTP | 언제 |
|---|---|---|
| `PICKUP_NOT_FOUND` | 404 | 요청·접수·박스가 없음 |
| `PICKUP_INPUT_INVALID` | 400 | 수량, 박스 구성, 일시, 까닭이 틀림 |
| `PICKUP_STATE_CONFLICT` | 409 | 지금 상태에서 할 수 없음. 본문 `detail`에 까닭 |
| `PICKUP_BOXES_REQUIRED` | 409 | 접수 결과 확인: 박스마다 담은 상품을 넣어 다시 보내야 함 |
| `PICKUP_RETRY_LIMIT` | 409 | 다시 접수할 수 있는 수(2번)를 다 씀. 까닭 `overLimitReason`(1~167자)을 넣어 다시 보내면 접수됨 (DC-267 A) |
| `PICKUP_NOT_DECIDED` | 409 | 공통코드에 목표 일수가 없음 |
| `PICKUP_AREA_NOT_SUPPORTED` | 409 | 회수할 수 없거나 확인되지 않은 지역 |
| `CARRIER_ERROR` (1차와 같음) | 502 | 택배사가 취소를 거절하거나 답이 없음. 같은 요청을 다시 보내면 이어짐 |

## 5. 사고

경로의 `{kind}`는 `shipment`(출고)나 `pickup`(회수)이고 나머지는 같다. 권한 (`DLV_SHIPMENT`, `READ`·`WRITE`), 담당 창고의 박스만(아니면 403). 개인정보가 없어 열람 사유를 묻지 않는다.
배상 결정, 이의, 받은 금액, 종결은 아래 "배상 청구부터 종결까지 (AD-57 B)" 장에 있다.

| 하는 일 | 경로 | 본문과 응답 |
|---|---|---|
| 목록 | `GET /api/admin/accidents/{kind}` | 조건 `trackingNo`, `caseNo`, `status`, `type`, `responsibleAdminId`, `openOnly`, `followupDue`(오늘까지 확인할 것), `noticeDueDays`(통지 기한이 n일 안), `page`, `size`(100까지), `sort=DUE`(가까운 기한부터, 없으면 최근 등록부터). `{page,size,totalCnt,items}`. 줄마다 다음 기한 하나를 준다: `NEXT_DEADLINE_CD`(NOTICE 통지, SUPPLEMENT 서류 보완, COMPENSATION 배상, LIABILITY 책임 소멸), `NEXT_DEADLINE_DT`, `DAYS_LEFT`(지났으면 음수). 끝난 사고는 null |
| 담당으로 고를 관리자 | `GET /api/admin/accidents/{kind}/admins` | `[{ADMIN_USER_ID, ADMIN_NM}]`. 상세에는 `responsibleAdminNm`, 이력에는 `CREATED_BY_ADMIN_NM`이 있다 |
| 박스 보기 (등록 창) | `GET …/boxes/{운송장 ID}` | `{box, lines, accidents}`. `accidents`는 이 박스의 지난 사고 |
| 상세 | `GET …/{id}` | `{accident, box, lines, pastAccidents, history, remainingLimitAmt, actions, closeReasons}` |
| 등록 | `POST …` 201 | `{"waybillId":4,"type":"PARTIAL_LOSS","detection":"CUSTOMER_REPORT","detectedAt":"2026-12-05T10:00:00","description":null,"responsibleAdminId":7,"nextFollowupAt":null,"recoveredDt":null,"pastChecked":false}` |
| 담당·일정 고치기 | `PUT …/{id}` | `{"description","responsibleAdminId","nextFollowupAt","rowVersion"}` |
| 유형 바꾸기 | `PUT …/{id}/type` | `{"type","recoveredDt","rowVersion"}` 청구 전, 상품을 잇기 전에만 |
| 상품 잇기 | `POST …/{id}/items` | `{"requestItemIds":[8],"rowVersion"}` 택배사 분실·훼손으로 확정한 상품만. 한 번 이으면 바꾸지 않음 |
| 택배사 통지 | `POST …/{id}/notification` | `{"at","rowVersion"}` |
| 접수 확인 | `POST …/{id}/acceptance` | `{"caseNo","at","rowVersion"}` |
| 배상 청구 | `POST …/{id}/claim` | `{"amount":68000,"at","expectedMethodCd":"FREIGHT_OFFSET","rowVersion"}` 1원부터 `remainingLimitAmt`까지. 방식은 비워도 됨 |
| 손해 서류 제출 | `POST …/{id}/proof` | `{"at","rowVersion"}` |
| 보완 요청 받음 / 보완 제출 | `POST …/{id}/supplement-request` / `…/supplement` | `{"at","dueDt","rowVersion"}` / `{"at","rowVersion"}` |
| 끝내기 | `POST …/{id}/close` | `{"reasonCd","reasonDesc","rowVersion"}` 상세의 `closeReasons`에 있는 것만 |

- 처리의 응답은 `{"accidentId","statusCd","rowVersion"}`이다.
- **1묶음과 달리 이 묶음의 상세는 칸 이름이 camelCase다**(`accidentTypeCd`, `courierNoticeDeadlineDt`, `rowVer`). 목록의 줄과 이력만 대문자 칸 이름이다.
- 유형 `TOTAL_LOSS`, `PARTIAL_LOSS`, `DAMAGE`, `DELAY`, `MISDELIVERY` / 상태 `RECEIVED` → `COURIER_NOTIFIED` → `COURIER_ACCEPTED` → `COMPENSATION_CLAIMED`(→ `COMPENSATION_DECIDED`) → `CLOSED` / 발견 `COURIER_NOTICE`, `CUSTOMER_REPORT`, `RETURN_INSPECTION`(회수만), `INTERNAL_CHECK` / 배상 방식 `BANK_TRANSFER`, `FREIGHT_OFFSET`, `MIXED` / 끝내는 까닭 `CLAIM_WITHDRAWN`, `NO_LOSS`, `DUPLICATE_CASE`, `LIABILITY_EXPIRED`(책임 소멸일이 지난 뒤).
- `actions`의 이름: `EDIT`, `CHANGE_TYPE`, `LINK_ITEMS`, `NOTIFY`, `ACCEPTED`, `CLAIM`, `PROOF`, `SUPPLEMENT_REQUEST`, `SUPPLEMENT_SUBMIT`, `CLOSE`. 값이 `null`이면 할 수 있고, 글자면 막힌 까닭이다.
- 기한은 등록할 때 계산해 저장한다. 도착을 모르는 연착은 비어 있고, 도착한 뒤 사고를 고칠 때 채워진다. 세 기간(통지 14일, 배상 30일, 책임 12개월)은 계약으로 확인한 값이 아니라 가정이라 화면에도 그렇게 적는다.
- 같은 박스에서 배상을 받은 적이 있으면 등록이 409 `ACCIDENT_CONFIRM_REQUIRED`다. 지난 사고를 보인 뒤 `pastChecked: true`로 다시 보낸다.

| 코드 | HTTP | 언제 |
|---|---|---|
| `ACCIDENT_NOT_FOUND` | 404 | 사고나 박스가 없음 |
| `ACCIDENT_INPUT_INVALID` | 400 | 금액, 날짜 순서, 담당이 틀림 |
| `ACCIDENT_STATE_CONFLICT` | 409 | 지금 할 수 없음. `detail`에 까닭 |
| `ACCIDENT_CONFIRM_REQUIRED` | 409 | 배상을 받은 적이 있는 박스 |
| `ROW_VERSION_CONFLICT` | 409 | 다른 사람이 먼저 고침 |

## 6. 운임표와 도서산간 기준

회사 전체의 값이라 창고 범위가 없다. 응답은 camelCase. **값을 넣은 사람은 확인할 수 없다**(409 `COURIER_BASIS_SELF_VERIFY`).

| 하는 일 | 운임표 `/api/admin/courier-rates` | 도서산간 `/api/admin/remote-areas` |
|---|---|---|
| 목록 `GET` | `type`(SHIP·PICKUP), `boxSize`, `area`, `date`, `unverifiedOnly`, `page`, `size` | `postalCode`, `area`, `source`, `date`, `unverifiedOnly`, `page`, `size` |
| 등록 `POST` 201 `{id}` | `{"contractNo","shipPickupTypeCd","serviceTypeCd","boxSizeCd","remoteAreaCd","minWeightGram","maxWeightGram","baseFreightAmt","surchargeFreightAmt","returnFreightAmt","vatIncluded","startDt","endDt","previousRateId","reasonCd","reasonDesc","documentRef"}` | `{"postalCode","legalDongCd","remoteAreaCd","regionNm","startDt","endDt","deliveryAvailable","pickupAvailable","unavailableReasonCd","deliveryAdditionalDays","pickupAdditionalDays","guaranteedArrivalAvailable","basisSourceCd","basisDocumentRef","basisDesc","basisVerifiedDt"}` |
| 고치기 `PUT /{id}` | `{"rate":{…},"rowVersion"}` 한 번도 쓰지 않은 행만 | `{"area":{…},"rowVersion"}` 확인 전이나 시작 전만 |
| 확인 `POST /{id}/verify` | `{"rowVersion"}` | 같음. "확인 필요" 행은 못 함 |
| 종료일 앞당기기 `POST /{id}/end` | `{"endDt","rowVersion"}` 넣은 사람이 아닌 관리자 | 같음 |
| 지우기 `DELETE /{id}?rowVersion=` | 쓴 적 없고 가리키는 행이 없을 때 | 쓴 적 없을 때 |

- 운임표만: `GET …/gaps?date=`는 무게 구간의 빈 곳이다. 무게는 "하한 초과, 상한 이하"이고 상한이 비면 제한이 없다. 반송 운임은 출고 단가에만, 할증은 일반 지역이 아닐 때만 넣는다.
- 사유 `INITIAL`, `RENEWAL`, `RATE_ADJUSTMENT`, `INPUT_CORRECTION`(이미 쓴 단가가 틀렸을 때. 조건·무게·기간은 이전 단가와 같아야 함). `correctedByCourierRateId`가 있으면 정정된 옛 행이다.
- 도서산간 "확인 필요"(`UNVERIFIED`)는 조건 칸을 모두 비운다. "가정"(`ASSUMPTION`)은 저장되지만 실제 업무에 쓰지 않는다. 일반 지역(`NONE`)은 법정동을 적은 예외에만 넣는다.
- 오류 `COURIER_BASIS_NOT_FOUND` 404, `COURIER_BASIS_INVALID` 400, `COURIER_BASIS_CONFLICT` 409(겹침, 이미 씀), `COURIER_BASIS_SELF_VERIFY` 409.
- 회수 박스는 무게를 잴 때 단가를 복사한다. 아직 연결하지 않은 것: 출고 운송장에 단가를 복사하는 것, 주문서와 도착 예정일이 도서산간 기준을 읽는 것.

## 바뀐 것

- 2026-12-25 처음 씀.
- 2026-12-25 서버 코드에 맞춤: 목록 조건과 박스 수, `RESEND`·`NOT_BOOKED`·`REFRESH_TRACKING`, 회수 요청 만들기의 목표일.
  상세에 더한 칸: 요청 `CLAIM_STATUS_CD`, `CLAIM_REQUESTED_AT`, `PICKUP_REASON_CD`, `REQUESTED_AT`, `DETAIL_ADDRESS`("***"), `PICKUP_REQUEST_NOTE_YN`, `MANUAL_CHECK_FLAGGED_AT`, `MANUAL_CHECK_RESOLVED_AT` /
  접수 `RESULT_PENDING_YN`, `REMOTE_AREA_CD` / 박스 `DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL`, `MANUAL_DELIVERY_BASIS_CN`, `MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_NM` /
  줄 `PICKUP_REQUEST_ID`, `OTHER_REQUEST_YN`(합친 박스의 다른 요청 상품), `COUNTED_BY_ADMIN_USER_NM` / 이력 `CREATED_BY_TYPE_CD`, `CREATED_BY_ADMIN_USER_NM`, `PICKUP_ID`(접수의 이력이면 값이 있음) / 이벤트 `EVENT_SOURCE_CD`, `PICKUP_FAILURE_REASON_CD`.
- 2026-12-25 합친 박스의 줄에 `ITEM_NM`, `COLOR_NM`, `SIZE_NM`. 상세에 `mergedItems`(지금 접수에 묶인 다른 회수의 상품: `PICKUP_REQUEST_ITEM_ID`, `PICKUP_REQUEST_ID`, 이름 3칸, `BOOKABLE_QTY`). 오류 `PICKUP_BOXES_REQUIRED`.
- 2026-12-25 회수 요청 만들기에서 목표일 칸을 뺐다(서버가 계산, DC-54 A). 한 박스에 두 반품이면 정정과 원인 확정은 그 상품의 회수가 끝났는지만 본다. 끝난 회수의 박스가 뒤늦게 오면 회수는 그대로이고 박스가 예외 처리함에 오른다. 5묶음(사고)과 6묶음(운임표·도서산간)을 더했다.
- 2026-12-25 반품 확인(1차 API)은 택배로 회수한 신청이면 창고에서 센 수량까지만 받는다. 넘으면 409 `WITHDRAWAL_RETURN_NOT_ALLOWED`. 반품 확인을 저장한 상품은 센 수량을 고치지 못한다. 그 상품의 택배 회수가 있으면 본문에 `"sentByCustomer"`를 꼭 넣는다: `false` 택배로 회수한 상품, `true` 고객이 직접 부친 상품(회수로 오고 있는 수량은 빼고 확인할 수 있다). 비우면 409다. 회수가 없는 상품은 비워도 전과 같다. **고르는 칸을 보일지는 상세의 값으로 정한다:** 관리자 주문 상세의 상품과 출고 상세의 요청 상품에 `RETURN_PICKUP_YN`(Y면 꼭 골라야 함), `RETURN_PICKUP_CONFIRMABLE_QTY`(택배로 와서 지금 확인할 수 있는 수량), `RETURN_PICKUP_OPEN_QTY`(택배로 받기로 했고 아직 확인하지 않은 수량)가 있다.
- 다음 묶음: 환급 기한과 세기 늦음, 반품 확인에 넘길 칸.

## 한 박스로 접수한 반품 하나만 취소 (DC-271 A)

- 요청 취소 API는 그대로입니다. 다른 반품과 함께 담기로 한 박스는 송장을 취소하지 않고, 취소한 상품만 접수 수량 0이 됩니다. 내 상품만 든 박스의 송장은 취소합니다. 화면은 "취소한 상품은 박스에서 빼 주세요"를 안내해 주세요.
- 창고가 셀 때 취소한 상품의 줄도 함께 보내야 합니다. 없으면 0입니다. 0이면 까닭을 묻지 않고 "넣지 않음"으로 끝납니다.
- 들어 있으면 취소한 요청의 상품에 `EXCESS_ARRIVED_QTY`가 생기고 그 요청이 예외 처리함에 오릅니다. `HANDLE_EXCESS`(돌려보냄 또는 새 반품)로 처리하면 예외도 함께 닫힙니다. 재고와 환불은 움직이지 않습니다.
- 박스가 통째로 분실되면 취소한 상품이 들어 있었는지 알 수 없어 예외 처리함에 올립니다. 담당자가 회수 기록과 증거를 보고 부족 원인을 고르며 근거를 적습니다(2026-12-25 답). 넣었다고 고른 상품의 환불은 분실 환불(CL-219)과 함께 만듭니다.

## 분실 환불 (CL-219 A)

- 따로 부르는 API는 없습니다. 회수가 끝났고, 온 상품의 반품 확인도 끝났고, 분실로 나눈 수량을 택배사가 모두 인정했을 때 서버가 그 자리에서 환불을 만듭니다. 인정은 "박스 분실" 통보이거나, 이어진 회수 사고의 전부·일부 승인입니다. 사고를 등록한 것만으로는 환불하지 않습니다.
- 신청 상품마다 까닭별로 한 번이고 환불 키는 택배사가 인정한 것 `WITHDRAW_LOST:{클레임 상품 번호}`, 심사로 받아들인 것 `WITHDRAW_LOST:{클레임 상품 번호}:REVIEW`입니다. 온 상품의 환불(`WITHDRAW:...`)과 따로 한 건입니다. 재고 기록은 만들지 않습니다.
- 신청의 상품에 `courierLostQty`(분실로 환불한 수량)가 생겼습니다. 승인 수량에 이 수량이 들어 있습니다. 상자에 없던 상품이 있으면 `itemResultCd`가 `PARTIALLY_APPROVED`입니다.
- 철회한 상품을 분실로 정하면(차이 확정에서 `courierLostQty`를 1 이상, 근거 필수) 관리자 대리 신청이 하나 생기고 그 신청으로 환불됩니다. 같은 상품을 이미 다시 신청했거나 반품했으면 409입니다.

## 철회한 상품 (22번의 물음에 대한 답)

- `boxes[].lines[].WITHDRAWN_YN`이 `Y`면 철회한 반품의 상품입니다. 한 박스에 함께 든 다른 회수 요청의 상품에도 나옵니다.
- 박스가 와서 철회한 상품이 들어 있으면 그 요청의 `items[].actions.HANDLE_EXCESS`로 처리합니다. `POST /api/admin/pickup-request-items/{id}/excess-handling`에 `{"handlingCd": "RETURN_TO_CUSTOMER" 또는 "REGISTER_NEW_RETURN", "rowVersion": 상품의 ROW_VER}`를 보냅니다. 앞의 것은 고객에게 돌려보내기, 뒤의 것은 새 반품으로 받기입니다.
- 박스가 통째로 분실되었으면 `lines[].actions.RESOLVE`(차이 확정)이고 `reason`이 꼭 있어야 합니다.

## 배상 청구부터 종결까지 (AD-57 B)

`{kind}`는 `shipment` 또는 `pickup`이고 모두 `rowVersion`을 보낸다. 권한은 (`DLV_SHIPMENT`, `WRITE`)와 담당 창고다.

| 처리 | API | 본문 |
|---|---|---|
| 청구 | `POST /api/admin/accidents/{kind}/{id}/claim` | `amount`, `at`, `expectedMethodCd`, `pastChecked` |
| 청구액 고치기 | `PUT …/claim` | `amount` |
| 택배사 결정 | `POST …/decision` | `decisionCd` `APPROVED_FULL`·`APPROVED_PARTIAL`·`REJECTED`, `approvedAmt`, `rejectionReason`(거절이면 필수), `at` |
| 잘못 적은 결정 고치기 | `PUT …/decision` | 위와 같음 |
| 이의 | `POST …/objection` | `ground`, `at` |
| 받은 금액 | `PUT …/received` | `totalAmt`(지금까지 받은 합계), `at` |
| 종결 | `POST …/close` | `reasonCd`, `reasonDesc` |

- **승인이 필요한 때:** 가장 크게 청구했던 금액보다 청구액을 낮출 때, 그 금액보다 덜 받고 끝낼 때(거절 수용, 청구 철회, 책임 기간 경과 포함), 같은 박스에서 같은 유형으로 이미 배상을 받았는데 다시 청구할 때.
- 승인이 필요한데 바로 처리하면 409 `ACCIDENT_APPROVAL_REQUIRED`다. 아래 "사고 승인 요청"으로 요청한다.
- `actions`에 `CHANGE_CLAIM`, `DECIDE`, `CORRECT_DECISION`, `OBJECT`, `RECEIVE`가 생겼다. 이미 지난 단계의 까닭은 "이미 한 단계입니다."로 바뀌었다. 회수 사고의 상세에는 `pickupRequestIds`(이 박스에 상품이 든 회수 요청)가 있다.
- 회수 사고의 분실을 택배사가 인정하면(전부·일부 승인) 같은 처리에서 고객 환불까지 끝난다. 결정을 나중에 고쳐도 이미 한 환불은 되돌리지 않는다.
- 상태 이력의 상세 사유는 이 처리들에서 정해진 모양의 JSON이다(확정설계_배송 2-14, 28-6). 화면은 그대로 보이지 말고 칸을 골라 보인다.

## 취소 까닭 (DC-273 B)

- 접수 취소의 `reasonCd`: `ADDRESS_CHANGED` 회수지 변경(보내지 않으면 이것), `OTHER` 그 밖.
- 요청 취소의 `reasonCd`: `CUSTOMER_SEND` 고객 직접 발송, `OTHER` 그 밖(보내지 않으면 이것). 이미 철회된 반품이면 고른 값과 상관없이 철회로 남는다.
- `reasonDesc`는 언제나 1~167자다. 비면 400 `PICKUP_INPUT_INVALID`.
- `CUSTOMER_SEND`로 취소하면 반품 신청은 그대로 살아 있고 회수 방법만 직접 발송으로 바뀐다. 물건이 오면 출고 상세나 주문 상세의 반품 확인으로 받는다.
- 회수 요청을 만들면 회수 방법이 택배 회수로 바뀐다. 한 신청에 회수 요청은 하나뿐이라, 취소한 뒤 다시 택배 회수로 바꿀 수는 없다.
## 2026-12-25에 바뀐 것

- 접수 본문에 `overLimitReason`(선택). 재접수 2번을 넘겨 접수할 때만 쓴다. 세 번째 회수 실패가 나면 접수의 예외 사유가 `PICKUP_RETRY_LIMIT_EXCEEDED`가 된다. 자동으로 철회하지 않는다.
- 집화 소식 없이 이동 중이나 도착이 먼저 와도 받는다. 이때 집화 일시는 비어 있다. 화면은 "집화 시각 모름"으로 보여 준다 (DC-269 A).

## 반품 사유 확정, 되찾은 상품, 고객 화면 (16번, 2026-12-25 오후, 가지 s16-return-decision)

### 반품 확인에 더한 칸 (대기-53, D23-40)

`POST /api/admin/order-items/{주문 상품 ID}/withdrawal-returns`와 `…/preview`의 본문에 더한다. 모두 비울 수 있다.

| 칸 | 뜻 |
|---|---|
| `confirmedReasonCd` | 검수하고 확정한 사유. 값은 반품 신청의 사유 8개. 비우면 신청 사유 그대로 처리하고, 귀책은 "사람이 확정하지 않음"으로 남는다 |
| `reasonChangeDesc`, `inspectionEvidenceDesc` | 바꾼 까닭과 검수 증빙(각 80자). 신청 사유와 다르게 확정하거나, 신청 없이 온 상품을 판매자 잘못으로 볼 때 꼭 필요하다 |
| `lostRefundedQty` | 분실로 이미 환불한 수량이 있는 상품일 때, 따로 보낸 다른 상품이라는 확인. 미리 보기가 준 값을 그대로 보낸다 |

- 미리 보기 응답에 `lostRefundedQty`와 `refundAmtByRequestedReason`(신청 사유 그대로였을 때의 환불액)이 있다. `refundAmt`와의 차이가 사유 때문에 달라지는 금액이다.
- `409 RETURN_LOST_REFUNDED`: 분실로 환불한 상품이다. 되찾은 상품이면 재고 화면의 현장 발견으로 넣는다.
- `409 RETURN_REASON_FIXED`: 이 신청의 일부를 이미 다른 사유로 환불했다. 신청 상품 하나에는 사유가 하나다.
- 반품 목록의 귀책 조건에 `UNDECIDED`(아직 사람이 확정하지 않은 진행 중 신청)를 더했고, 행에 `confirmedReasonCd`와 `faultDecided`가 있다.
- 고객에게 보내는 사유 변경 알림은 NS-126의 답 뒤에 넣는다.

### 되찾은 상품의 배상 반환 (DC-280 A)

사고 승인 요청의 유형 `COMPENSATION_REPAYMENT`로 요청한다(아래). 끝난 사고이고 받은 배상금이 있어야 한다. 되찾은 날은 사고를 등록한 날부터 오늘까지다. 상품을 먼저 찾고 배상이 나중에 들어온 경우도 받는다(DC-283 A). 사고 상세의 `approvals.repaidAmt`가 이미 돌려주기로 한 합계다. 사고와 고객 환불은 바뀌지 않는다.

### 고객 화면

| 주소 | 내용 |
|---|---|
| 주문 상세와 로그인 없는 조회의 `waybills[]` | `receiptMethodCd`, `failureReasonCd`, `redeliveryDt`, `hasHistory`를 더했다 |
| `GET /api/members/orders/{주문번호}/waybills/{송장번호}/events?size=10&cursor=` | `{items:[{eventId, occurredAt, statusCd, locationNm}], nextCursor}`. 최신부터. 출고와 회수 송장이 같은 주소다. 무효로 한 기록과 받아들일 수 없는 기록은 뺀다 |
| 반품 응답 `claims[].pickup` | 택배 회수가 있을 때만. 진행 상태, 가린 이름, 도로명 주소, 박스, 주소를 바꿀 수 있는지 |
| `GET`·`PUT /api/members/orders/{주문번호}/returns/{클레임번호}/pickup-address` | 본인에게만 원문. 접수했으면 `409 PICKUP_STATE_CONFLICT`, 읽은 뒤 바뀌었으면 `409 ROW_VERSION_CONFLICT`, 저장하면 204 |

송장 상태 이름은 다른 고객 응답과 같이 `INVOICE_ISSUED`, `RETURNING`, `RETURNED`를 쓴다.

## 사고 승인 요청 (DC-281 A, DC-282 A)

요청 → 목록에서 다른 관리자가 승인 → 같은 트랜잭션에서 사고에 저장한다. 사고 하나에 기다리는 요청은 하나뿐이다.

| 처리 | API | 권한 |
|---|---|---|
| 요청 | `POST /api/admin/accidents/{shipment|pickup}/{사고 ID}/approval-requests` (multipart: `request` JSON, `files` 1~5개, 하나에 10MB, PDF·JPEG·PNG) | `WRITE` |
| 목록 | `GET /api/admin/accident-approvals?statusCd=&typeCd=&kind=&requestedBy=&decidable=&page=&size=` | `READ` |
| 대기 건수 | `GET /api/admin/accident-approvals/pending-count` → `{pendingCnt}` | `READ` |
| 상세 | `GET /api/admin/accident-approvals/{id}` → `request`, `evidence[{n,type,size}]`, `actions{처리: 막힌 까닭 또는 null}` | `READ` |
| 증빙 | `GET /api/admin/accident-approvals/{id}/evidence/{n}` (요청한 본인 또는 승인 권한) | `READ` |
| 승인, 반려 | `POST /api/admin/accident-approvals/{id}/approve`, `/reject` 본문 `reason`, `rowVersion` (반려는 `reason` 필수) | `APPROVE` |
| 철회 | `POST /api/admin/accident-approvals/{id}/withdraw` (요청한 본인만) | `WRITE` |

모두 메뉴 `DLV_SHIPMENT`와 담당 창고다.

- `request`: `typeCd`, `amount`, `closeReasonCd`(덜 받기와 청구 철회만), `recoveredDt`·`recoveredItemCondition`(배상금 돌려주기만), `reason`(500자, 개인정보 없이), `requestKey`(UUID, 같은 키면 처음 요청을 돌려줌), `rowVersion`(사고의 행 버전).
- 유형과 `amount`: `REDUCED_SETTLEMENT` 받고 끝낼 금액, `CLAIM_AMOUNT_REDUCTION` 낮춘 청구액, `CLAIM_WITHDRAWAL` 0, `DUPLICATE_CLAIM` 다시 청구할 금액, `COMPENSATION_REPAYMENT` 돌려줄 금액.
- 상태: `PENDING` → `APPROVED`, `REJECTED`, `WITHDRAWN`, `INVALIDATED`. 끝난 요청은 고치지 않고 새로 요청한다.
- **요청한 뒤 사고가 바뀌었으면** 승인해도 저장되지 않는다. 오류가 아니라 200에 `statusCd = INVALIDATED`와 `reason`이 온다. 화면은 이것을 실패로 알려야 한다. 목록의 `STALE_YN = Y`가 미리 알려 준다.
- 요청한 사람과 그 사고를 청구한 사람은 승인도 반려도 못 한다. 최고 관리자도 같다.

## 고객이 부담하는 반품 배송비 (CL-217 A)

반품 확인의 미리 보기와 저장 응답에 `returnShippingFeeDeductedAmt`가 있다. `refundAmt`는 이미 뺀 금액이다. 규칙:

1. 택배로 회수한 반품만이다. 고객이 직접 부쳤거나 택배사가 잃어버린 상품은 빼지 않는다. 판매자 잘못이면 빼지 않는다.
2. 단순 변심과 사이즈 사유는 신청할 때 등급의 월 무료 횟수를 먼저 쓴다.
3. 한 회수에 한 번이다. 번호가 가장 작은 살아 있는 반품이 낸다. 다른 반품이 이미 냈거나 무료 횟수를 썼거나 환불액이 없어 못 냈으면 나머지는 면제(`SAME_PICKUP_CHARGED`)다.
4. 환불액보다 배송비가 크면 같은 반품의 다음 환불에서 나머지를 뺀다.
5. **이미 환불한 반품의 면제는 다시 매기지 않는다.** 한 상자의 둘째를 "첫째가 낼 것"이라는 까닭으로 면제한 뒤 첫째가 철회, 판매자 잘못, 분실로 끝나면 그 회수의 배송비는 아무도 내지 않는다. 환불을 끝낸 고객에게 나중에 다시 청구하지 않으려는 것이다. 반대로 아직 환불하지 않은 반품은 철회된 것을 빼고 다시 셈한다.

## 출고 박스의 무게와 운임 (배송 DC-252 A, 시험 전)

- `POST /api/admin/waybills/{id}/pack-verification` 본문에 `"weightGram": 1200`(1~100000, 비워도 됨)을 더한다. 그날의 출고 운임표에서 맞는 단가를 골라 운송장에 복사한다. 무게를 비우면 무게 구간이 하나뿐인 단가만 고른다. 맞는 단가가 없어도 포장 확인과 출발은 그대로 된다.
- 출고 상세의 운송장에 `WEIGHT_GRAM_VAL`, `BASE_FREIGHT_AMT`, `SURCHARGE_FREIGHT_AMT`(택배사에 낼 금액, 없으면 null)가 있다. 고객이 낸 배송비가 아니다.

## 오지 않은 반품 상품의 심사 (클레임 CL-220 A, 시험 전)

고객은 보냈다는데 창고에 오지 않았고 택배사도 분실을 인정하지 않은 상품을 담당자가 근거를 적어 올리고, **다른** 관리자가 승인하거나 거절한다. 메뉴 `DLV_SHIPMENT`, 담당 창고만. 신청 상품 번호(`claimItemId`)로 부르고 `rowVersion`은 상세의 `item.claimRowVer`다.

| 하는 일 | API | 본문 | 권한 |
|---|---|---|---|
| 목록 | `GET /api/admin/lost-claims?stage=&page=&size=` | - | READ |
| 상세 | `GET /api/admin/lost-claims/{claimItemId}` | - | READ |
| 심사 요청 | `POST …/{claimItemId}/review-requests` | `{"basis":"상자 무게가 두 벌과 같음","evidence":"저울 사진","opinion":"ACCEPT","rowVersion":3}` `opinion`은 ACCEPT, REJECT | WRITE |
| 승인 | `POST …/approve` | `{"reason":"…","rowVersion":4}` 내부 글. 고객에게 가지 않는다 | APPROVE |
| 거절 | `POST …/reject` | `{"internalOpinion":"…","customerReason":"…","rowVersion":4}` | APPROVE |
| 이의 적기 | `POST …/objections` | `{"content":"…","rowVersion":6}` | WRITE |

- 목록의 `STAGE`: `START` 심사를 시작해야 함(이의를 받은 것도), `REVIEW` 결정을 기다림, `REJECTED`, `APPROVED`. `TARGET_DT`는 회사 안의 심사 목표일이고 `OVERDUE_YN = Y`가 맨 위에 온다. 넘겨도 저절로 거절하지 않는다. `MISSING_QTY`는 오지 않은 수량.
- 상세의 `actions`: `REQUEST`, `DECIDE`, `OBJECT`마다 지금 할 수 없는 까닭(할 수 있으면 null). `steps`는 지금까지의 단계이고 `detail`은 JSON 글(`qty`, `opinion`, `why`, `evidence`, 거절이면 `customerReason`)이다. 단계마다 한 사람(`adminNm`)과 때(`occurredAt`)가 있다. `review`는 심사 목표일 `targetDt`, 요청한 때 `requestedAt`, 결정한 때 `decidedAt`, 걸린 날수 `days`(결정 전이면 오늘까지)이고, 이의를 받으면 새로 센다.
- 409 `PICKUP_STATE_CONFLICT`: 스스로 요청한 것을 결정, 앞서 거절한 사람이 이의를 다시 결정, 온 상품의 반품 확인이 먼저, 오지 않은 상품이 없음. 409 `ROW_VERSION_CONFLICT`: 그사이 바뀜. 글자 수: 판단 근거 120, 확인한 자료 80, 승인한 까닭 200, 내부 심사 의견 120, 고객에게 알릴 까닭 140, 이의 200. 빈 글이나 넘는 글은 400.
- **`customerReason`은 고객에게 그대로 간다.** 입력 칸 옆에 그렇게 적어 주세요. `internalOpinion`은 관리자 상세(`steps`의 `why`)에만 있고 고객이 읽는 응답과 알림에는 없다. 승인하면 그 자리에서 환불 요청이 만들어지고 재고는 바뀌지 않는다.
- 회수 기한이 지난 반품은 1시간마다 배치가 정리한다(CL-216 A). 고객 책임이 확인된 것만 끝내고, 나머지는 회수 예외 처리함에 사유 `OTHER`로 올라온다. 회수 상세의 `request`에 `PICKUP_DUE_AT`(회수 기한)과 `PICKUP_OVERDUE_YN`(지났으면 Y)이 있다.
- 회수 상세의 `items`마다 `LOST_CLAIM_ITEM_ID`: 심사가 있거나 시작해야 하면 심사 화면으로 가는 신청 상품 번호, 아니면 null.
- 택배사가 일부만 인정했으면 그만큼은 바로 환불하고 나머지만 심사한다. 거절한 뒤라도 택배사가 인정하면 그 수량은 저절로 환불한다.
- 거절 안내는 끄는 스위치가 없다. 거절은 이 화면(API)에서만 할 수 있어, 화면이 없으면 나갈 일이 없다.

## 반품 확인의 검수 사유 (IM-1425 A, 관리자 화면 22번과 같은 묶음)

- 저장 `POST /api/admin/order-items/{주문 상품}/withdrawal-returns`: `confirmedReasonCd`가 꼭 있어야 한다. 없으면 400 `INVALID_REQUEST`. 미리 보기는 없어도 되고, 없으면 고객 사유로 셈한다.
- 고객 사유와 다르면 `reasonChangeDesc`, `inspectionEvidenceDesc`가 필수(각각 80자까지).
- 관리자 주문의 반품 신청 `reasonChanges[]`: `at, adminNm, claimItemId, seq, fromCd, toCd, refundBefore, refundAfter, why, evidence`. 오래된 것부터. 사유를 바꾸지 않고 확정한 기록도 나온다(fromCd = toCd). 신청 없이 온 상품은 fromCd가 대리 신청의 사유다.
- 출고 상세 `items[].RETURN_REASON_CD`: 가장 먼저 채워질 신청의 고객 사유. 진행 중 신청이 없으면 없음.
- 반품 목록 `items[]`: `pickup`(Y/N), `pickupConfirmableQty`, `pickupOpenQty`. 출고 상세의 `RETURN_PICKUP_*`와 같은 셈이고 주문 상품 기준이다(한 상품에 신청이 둘이면 두 줄에 같은 값). 주문 상세의 주문 상품에는 대문자 이름으로 이미 있다.
