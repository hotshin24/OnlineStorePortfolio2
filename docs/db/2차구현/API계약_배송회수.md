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
| 부족 원인 나누기 | `POST …/{id}/items/{itemId}/difference` | `{"courierLostQty":0,"notPackedQty":1,"otherBoxQty":0,"rowVersion":1}` (합 = 부족 수량) |
| 분실된 박스 확정 | `POST …/{id}/loss-confirmation` | `{"rowVersion":3}` |
| 초과 상품 처리 | `POST /api/admin/pickup-request-items/{id}/excess-handling` | `{"handlingCd":"RETURN_TO_CUSTOMER","rowVersion":3}` 또는 `REGISTER_NEW_RETURN` |

세기의 `rowVersion`은 박스, 정정과 원인은 줄, 초과 처리는 요청 상품의 `ROW_VER`이다.

## 4. 요청, 접수, 취소

| 하는 일 | 경로 | 본문 |
|---|---|---|
| 회수 요청 만들기 (승인된 반품 신청) | `POST /api/admin/pickup-requests` 201 | `{"claimNo":"C20261209-104233","internalPickupTargetDt":"2026-12-10","desiredPickupDt":null,"requestNote":null}` 회수지는 주문의 배송지를 복사. 목표일은 필수(회사 기준 일수가 정해지면 서버가 계산하고 받은 값은 쓰지 않음). 응답 `{"pickupRequestId":12}` |
| 회수지 변경 | `PUT …/pickup-requests/{id}/sender` | `{"name":"","mobilePhone":"","postalCode":"","roadAddress":"","lotNumberAddress":null,"legalDongCd":null,"detailAddress":"","placeCd":"DOOR","requestNote":null,"rowVersion":0}` |
| 택배 접수 | `POST /api/admin/pickups` 201 | `{"pickupRequestIds":[12],"boxes":[{"boxSizeCd":"MEDIUM","lines":[{"pickupRequestItemId":21,"qty":3}]}]}` |
| 접수 결과 다시 확인 | `POST …/pickups/{id}/result-check` | 없음. 택배사 답에 박스 구성이 없으면 409 `PICKUP_BOXES_REQUIRED`이고, 그때만 `{"boxes":[…]}`를 넣어 다시 보냄 |
| 같은 접수 다시 보내기 (택배사에 없다고 확인된 뒤) | `POST …/pickups/{id}/resend` | `{"boxes":[…]}` |
| 택배사에 접수되지 않음으로 닫기 | `POST …/pickups/{id}/not-booked` | `{"reasonDesc":"전화로 확인"}` |
| 접수 취소 (집화 전. 요청은 접수 대기로) | `POST …/pickups/{id}/cancel` | `{"reasonDesc":"회수지 변경"}` |
| 회수 요청 취소 | `POST …/pickup-requests/{id}/cancel` | `{"reasonDesc":"고객이 철회","rowVersion":2}` |
| 추적 다시 읽기 | `POST …/pickup-waybills/{id}/tracking-refresh` | 없음 |

접수 응답: `{"pickupId":20,"resultPending":false,"courierBookingNo":"B68…","scheduledVisitDt":"2026-12-11","trackingNos":["68…"]}`. 택배사 답을 받지 못하면 `resultPending: true`이고 201이다. 이때 다시 접수하면 409.

## 오류

| 코드 | HTTP | 언제 |
|---|---|---|
| `PICKUP_NOT_FOUND` | 404 | 요청·접수·박스가 없음 |
| `PICKUP_INPUT_INVALID` | 400 | 수량, 박스 구성, 일시, 까닭이 틀림 |
| `PICKUP_STATE_CONFLICT` | 409 | 지금 상태에서 할 수 없음. 본문 `detail`에 까닭 |
| `PICKUP_BOXES_REQUIRED` | 409 | 접수 결과 확인: 박스마다 담은 상품을 넣어 다시 보내야 함 |
| `PICKUP_NOT_DECIDED` | 409 | 답을 기다리는 규칙: 회수 실패 뒤 다시 접수(DC-267), 한 박스에 섞인 요청의 취소(DC-271) |
| `PICKUP_AREA_NOT_SUPPORTED` | 409 | 회수할 수 없거나 확인되지 않은 지역 |
| `CARRIER_ERROR` (1차와 같음) | 502 | 택배사가 취소를 거절하거나 답이 없음. 같은 요청을 다시 보내면 이어짐 |

## 5. 사고

다음 묶음에서 쓴다.

## 바뀐 것

- 2026-12-25 처음 씀.
- 2026-12-25 서버 코드에 맞춤: 목록 조건과 박스 수, `RESEND`·`NOT_BOOKED`·`REFRESH_TRACKING`, 회수 요청 만들기의 목표일.
  상세에 더한 칸: 요청 `CLAIM_STATUS_CD`, `CLAIM_REQUESTED_AT`, `PICKUP_REASON_CD`, `REQUESTED_AT`, `DETAIL_ADDRESS`("***"), `PICKUP_REQUEST_NOTE_YN`, `MANUAL_CHECK_FLAGGED_AT`, `MANUAL_CHECK_RESOLVED_AT` /
  접수 `RESULT_PENDING_YN`, `REMOTE_AREA_CD` / 박스 `DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL`, `MANUAL_DELIVERY_BASIS_CN`, `MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_NM` /
  줄 `PICKUP_REQUEST_ID`, `OTHER_REQUEST_YN`(합친 박스의 다른 요청 상품), `COUNTED_BY_ADMIN_USER_NM` / 이력 `CREATED_BY_TYPE_CD`, `CREATED_BY_ADMIN_USER_NM`, `PICKUP_ID`(접수의 이력이면 값이 있음) / 이벤트 `EVENT_SOURCE_CD`, `PICKUP_FAILURE_REASON_CD`.
- 2026-12-25 합친 박스의 줄에 `ITEM_NM`, `COLOR_NM`, `SIZE_NM`. 상세에 `mergedItems`(지금 접수에 묶인 다른 회수의 상품: `PICKUP_REQUEST_ITEM_ID`, `PICKUP_REQUEST_ID`, 이름 3칸, `BOOKABLE_QTY`). 오류 `PICKUP_BOXES_REQUIRED`.
- 다음 묶음: 환급 기한과 세기 늦음, 가림 해제, 예외 처리 완료, 반품 확인에 넘길 칸, 박스 무게, 사고.
