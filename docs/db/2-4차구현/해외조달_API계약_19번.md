# 해외 조달 API 계약 (19번, 2026-12-25)

브랜치 `s19-phase4-import`. **시험이 아직 끝나지 않았다.** 메뉴는 모두 `SCM_IMPORT_COST`(생산 담당 조회·등록, 재무 담당 조회). 경로 앞은 `/api/admin`.

## 1. 외화 발주 (발주 화면, 메뉴 SCM_PURCHASE_ORDER)

- 발주 본문의 `currencyCd`(KRW, USD, CNY, VND, EUR, JPY), `incotermsCd`(DOMESTIC, FOB, CIF, DDP), `productionPlanId`가 열렸다. 비우면 협력사의 기본값이다.
- 외화 발주는 승인된 생산 계획이 필수다. 해외 인도(FOB, CIF, DDP)는 외화로만 낸다.
- 단가는 원·엔·동이면 정수, 달러·위안·유로면 소수 4자리까지. 줄 금액은 통화의 소수 자리(0이나 2)로 반올림한다.
- 발주 상세에 `planExchangeRateVal`(1단위당 원화), `planRateBaseDt`(쓴 고시 일자), `plannedTotalKrwAmt`, `productionPlanId`가 더해졌다. 확정 전의 환율은 어림값이고 확정할 때 그날 값으로 바뀐다.
- 확인한 매매기준율이 최근 10일 안에 없으면 409 `EXCHANGE_RATE_NOT_READY`.
- 배에 실은 수량보다 적게 줄이거나, 실은 물건이 들어오기 전에 단가를 바꾸면 409.
- 협력사 등록에서도 거래 통화와 인도 조건을 고를 수 있다.

## 2. 환율

| 할 일 | API |
|---|---|
| 목록 | `GET /exchange-rates?currencyCd=&typeCd=&from=&to=&unverifiedOnly=&page=&size=` |
| 등록 | `POST /exchange-rates` {currencyCd, exchangeRateTypeCd(BASE_RATE 매매기준율, CUSTOMS_RATE 과세환율), applyStartDt, applyEndDt, rateNoticeDt, exchangeRateVal} |
| 정정 | `POST /exchange-rates/{id}/correct` {exchangeRateVal, rateNoticeDt, reason} |
| 확인 | `POST /exchange-rates/{id}/verify` 넣은 사람은 409 |

엔과 동은 100단위 고시 숫자를 그대로 넣는다. `stateCd`: UNVERIFIED(확인 전, 쓰지 않음), IN_USE, CORRECTED.

## 3. 선적과 통관

| 할 일 | API |
|---|---|
| 목록 | `GET /cargo-shipments?billOfLadingNo=&stage=&orderNo=&page=&size=` 단계 `stageCd`: SHIPPED, ARRIVED, DECLARED, CLEARED |
| 고를 값 | `GET /cargo-shipments/options?orderNo=` → `plans`(다 싣지 않은 입고 예정: plannedQty, shippedQty, currencyCd…), `vendors`(vendorTypeCd: FORWARDER, CUSTOMS_BROKER, INSPECTION_AGENCY, PRODUCTION_SUPPLIER) |
| 상세 | `GET /cargo-shipments/{id}` → 선적 칸 + `items` + `charges` |
| 등록 | `POST /cargo-shipments` {billOfLadingNo, forwarderVendorId, transportModeCd(SEA, AIR, EXPRESS), loadingPortNm, dischargePortNm, departedAt, expectedArrivalAt, containerCnt, boxCnt, items: [{inboundPlanId, shippedQty}]} |
| 고침 | `PUT /cargo-shipments/{id}` {updatedAt, shipment: 등록과 같은 칸} B/L 번호, 출항 일시, 상품은 바뀌지 않는다 |
| 출항 일시·수량 정정 | `POST /cargo-shipments/{id}/correct` {updatedAt, departedAt, items: [{cargoShipmentItemId, shippedQty}], reason} |
| 도착 | `POST /cargo-shipments/{id}/arrive` {updatedAt, arrivedAt} |
| 수입신고 저장 | `PUT /cargo-shipments/{id}/customs` {updatedAt, customs: {importDeclarationNo, declaredDt, customsBrokerVendorId, customsValueKrwAmt, customsDutyAmt, importVatAmt, items: [{cargoShipmentItemId, hsCodeNo, customsDutyRt, dutyRateEvidenceCn, goodsCustomsAmt, freightCustomsAmt, insuranceCustomsAmt, providedMaterialCustomsAmt, otherCustomsAmt, customsDutyAmt, importVatAmt}]}} 여러 번 저장할 수 있고 보내지 않은 상품 줄은 그대로 |
| 통관 완료 | `POST /cargo-shipments/{id}/clear` {updatedAt, clearedDt, importTaxInvoiceNo} |

- `updatedAt`은 상세에서 받은 값을 그대로 보낸다. 한 번도 고치지 않은 선적이면 null이다. 다르면 409 `ROW_VERSION_CONFLICT`.
- 상품 합계가 신고필증과 다르면 409 `CARGO_CUSTOMS_MISMATCH`와 `differences`(칸 이름 → 상품 합계 − 신고필증).
- `items[].dutyDifferenceAmt`는 세율로 계산한 관세 − 실제 관세. 0이 아니면 보인다.
- 과세환율은 신고 일자의 것을 서버가 넣는다. 없으면 409 `EXCHANGE_RATE_NOT_READY`.
- 실은 상품의 브랜드를 모두 맡은 관리자만 고칠 수 있다. 하나라도 맡으면 볼 수 있다.

## 4. 부대비 청구

| 할 일 | API |
|---|---|
| 발주에 붙인 청구 | `GET /landed-cost-charges?orderNo=` (선적에 붙인 것은 선적 상세의 `charges`) |
| 등록 | `POST /landed-cost-charges` {billingVendorId, landedCostTypeCd, cargoShipmentId 또는 purchaseOrderNo, currencyCd, chargeForeignAmt(부가세 뺌), vatAmt, evidenceNo, evidenceLineSn, billedDt, evidenceIssuedDt} |
| 취소 | `POST /landed-cost-charges/{id}/cancel` {rowVer, reason} 원가에 나눈 뒤에는 409 |

비용 종류: SEA_FREIGHT, AIR_FREIGHT, DOMESTIC_FREIGHT, CUSTOMS_FEE, CUSTOMS_DUTY(선적에만), INSURANCE, INSPECTION_FEE, OTHER.
같은 청구를 다시 넣으면 409 `LANDED_COST_CHARGE_DUPLICATE`와 `landedCostChargeId`. 청구서 한 장을 둘로 나누면 `evidenceLineSn`을 2로 한다. `lateChargeYn`이 Y면 원가를 이미 확정한 뒤에 온 청구다.

## 5. 28번이 이을 곳

- `com.shop.importing.service.CargoOutcomeHandler`: departed, corrected, cleared, chargesChanged. 선적과 같은 트랜잭션이다. FOB·CIF의 매입 확정은 departed에서 한다.
- `ReceiptOutcomeHandler.Line`에 `currencyCd`, `incotermsCd`가 더해졌다. FOB·CIF의 입고에서는 원가만 만든다. 입고 줄이 어느 선적의 것인지는 입고가 모른다: 같은 예정이 두 배로 오면 먼저 출항한 선적부터 채우는 방법이 있다(28번이 정함).
- `com.shop.sourcing.service.ProductionPlanGate`: requireApproved(계획, 스타일), ordered(계획). `ProductionPlanService`가 이 인터페이스를 구현하면 저절로 이어진다.
- 환율은 `ExchangeRateService.base(통화, 일자)`, 금액은 `ExchangeRateService.amount`와 `krw`를 쓴다. 두 곳이 다르게 반올림하지 않게 한다.

## 6. 정한 해석 (확인받지 않음)

1. 은행이 쉬는 날은 앞의 가장 가까운 고시를 쓰고 10일이 넘으면 막는다.
2. 한 선적에는 같은 통화의 발주만 싣는다(과세환율 칸이 하나).
3. 도착 예정이 입고 예정일보다 늦으면 예정일을 그날로 미룬다. 당기지는 않는다.
4. FOB·CIF는 실은 수량까지만 입고된다.
5. 선적은 출항한 뒤에 등록하고, 잘못 실은 줄은 지우지 못한다(매입 원장이 가리킨다). 수량만 1 이상으로 고친다. 통관을 끝낸 뒤의 수정신고는 아직 없다.
