"""배송 2차 이름 변경 후보 대응표 (결정 대기 38번, 사용자 승인 전). 지금 원본과 V50은 왼쪽(지금 이름)을 쓴다.
승인되면 이 표로 phase2.py·data.py·related.py·testdata/rows.py·ddl/neg/neg_DLV2.sql을 바꾸고 util/p2_sql.py와 gen_next.py를 다시 돌린다. 승인 전에는 아무것도 하지 않는다."""
TABLES = {'DLV_TRACKING_EVENT': 'DLV_SHIPMENT_TRACKING_EVENT'}
_ACC = {'DETECTED_BY_CD': 'DETECTION_METHOD_CD', 'ACCIDENT_DESC': 'ACCIDENT_CN', 'COMPENSATION_REJECT_REASON_DESC': 'COMPENSATION_REJECTION_REASON_CN'}
COLUMNS = {
    'DLV_WAYBILL_ACCIDENT': {'WAYBILL_ID': 'SHIPMENT_WAYBILL_ID', **_ACC},
    'DLV_PICKUP_WAYBILL_ACCIDENT': _ACC,
    'DLV_PICKUP_REQUEST': {'LAST_PICKUP_FAIL_REASON_CD': 'LAST_PICKUP_FAILURE_REASON_CD'},
    'DLV_PICKUP': {'PICKUP_REQUESTED_AT': 'PICKUP_BOOKED_AT', 'PICKUP_FAIL_REASON_CD': 'PICKUP_FAILURE_REASON_CD'},
    'DLV_PICKUP_WAYBILL': {'INVOICE_ISSUED_AT': 'WAYBILL_ISSUED_AT', 'DELIVERY_EVIDENCE_EVENT_CD': 'DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL', 'MANUAL_DELIVERY_BASIS_DESC': 'MANUAL_DELIVERY_BASIS_CN',
                           'MANUAL_DELIVERY_INPUT_ADMIN_USER_ID': 'MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID'},
    'DLV_PICKUP_STATUS_HIST': {'CHANGE_REASON_DESC': 'CHANGE_REASON_CN'},
    'DLV_TRACKING_EVENT': {'CORRECTION_REASON_DESC': 'CORRECTION_REASON_CN'},
    'DLV_PICKUP_TRACKING_EVENT': {'CORRECTION_REASON_DESC': 'CORRECTION_REASON_CN', 'PICKUP_FAIL_REASON_CD': 'PICKUP_FAILURE_REASON_CD'},
    'DLV_COURIER_INTERFACE_LOG': {'PROCESS_FAIL_REASON_CD': 'PROCESS_FAILURE_REASON_CD'},
    'DLV_REMOTE_AREA_POSTCODE': {'BASIS_CHECKED_DT': 'BASIS_VERIFIED_DT'},
}
if __name__ == '__main__':  # 대응표의 지금 이름이 원본에 있고 새 이름과 겹치지 않는지 본다
    import data
    B = {t['t']: {c[0] for g in t['cols'] for c in (g[1] if isinstance(g[1], list) else [g])} for t in data.T}
    for t, m in COLUMNS.items():
        for a, b in m.items(): assert a in B[t] and b not in B[t], (t, a, b)
    print('대응', sum(map(len, COLUMNS.values())), '칸, 테이블', len(TABLES))
