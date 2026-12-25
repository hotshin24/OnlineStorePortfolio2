"""선반 창고의 작업 기록을 주문 10년 삭제(ORD_TEN_YEAR_PURGE_ONE)에 넣는 단계 (17번). 2번의 ddl/next/purge.py가 STEPS에 옮긴다.
피킹 줄과 포장 확인은 선반 이동 기록, 실사, 선반 이동 작업이 함께 가리켜 주문 하나만 떼어 지울 수 없다. 창고 작업의 보관 기간(WC-193 A, 완료 + 36개월) 뒤에 창고 작업이 따로 지운다.
그 작업이 밀려 기록이 남아 있으면 그 주문만 건너뛰고 다음에 다시 본다. 그 정리 작업은 아직 없다: 선반 재고를 켜는 판에 함께 만든다(보관 기간 값도 그때 승인받는다)."""
STEPS = [
 ('창고의 피킹 줄이나 포장 확인이 남으면 건너뜀', 'SKIP', '4차', 'WC-193 A', """
  IF EXISTS (SELECT 1 FROM DLV_SHIPMENT_REQUEST r JOIN DLV_SHIPMENT_REQUEST_ITEM i ON i.SHIPMENT_REQUEST_ID = r.SHIPMENT_REQUEST_ID JOIN SCM_PICKING_LINE k ON k.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID
              WHERE r.ORDER_ID = p_order) THEN LEAVE one; END IF;
  IF EXISTS (SELECT 1 FROM TMP_ORD10_SHIPMENT t JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_ID = t.SHIPMENT_ID JOIN SCM_PACK_VERIFICATION v ON v.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID) THEN LEAVE one; END IF;
"""),
]
GUARDS = {STEPS[0][0]: {('SCM_PICKING_LINE', 'DLV_SHIPMENT_REQUEST_ITEM'), ('SCM_PACK_VERIFICATION', 'DLV_SHIPMENT_WAYBILL')}}
