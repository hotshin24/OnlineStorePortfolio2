# 공통코드 그룹 한글 이름 고정 (공통 명명 정책 2026-12-21 승인 목록 NS-96~NS-109)
# 그룹 한글 이름은 생성기가 처음 쓰는 컬럼의 논리명에서 만든다. 컬럼 논리명을 승인 목록대로 바꾸면 그룹 이름도 따라 바뀌므로,
# 승인 목록이 정한 그룹 한글명과 바꾸지 않기로 한 그룹 한글명을 여기 적어 생성기가 이 값을 쓴다.
GROUP_KO = {
    'MEMBER_GRADE_CHANGE_REASON': '회원 등급 변경 사유',  # 1033
    'MEMBER_WITHDRAWAL_REASON': '회원 탈퇴 사유',  # 1050
    'STYLE_OPERATION_TYPE': '스타일 운영 구분',  # 1082
    'PRODUCT_SALE_STATUS': '상품 판매 상태',  # 1085
    'PRICE_ROW_TYPE': '가격 이력 행 종류',  # 1105
    'PRICE_REVOCATION_REASON': '가격 철회 사유',  # 1107
    'PRICE_CHANGE_REQUEST_STATUS': '가격 변경 요청 진행 상태',  # 1108
    'PRICE_CHANGE_APPROVAL_STATUS': '가격 변경 요청 결재 상태',  # 1109
    'STYLE_DISPLAY_CONTENT_TYPE': '표시 내용 유형',  # 1113
    'ITEM_NOTICE_GROUP': '게시 당시 상품정보제공고시 품목군',  # 1114
    'MEMBER_WITHDRAWAL_TYPE': '탈퇴 유형',  # 1121
    'PREORDER_SUSPENSION_REASON': '신규 예약 접수 중지 사유',  # 1142
    'MEDIA_USAGE_STOP_REASON': '미디어 전체 사용 중지 사유',  # 1206
    'PRICE_APPLY_END_CHANGE_TYPE': '가격 적용 종료 변경 유형',  # 1213
    'PRICE_APPLY_END_CHANGE_REASON': '종료 변경 사유',  # 1214
    'PRICE_APPLY_END_CHANGE_STATUS': '종료 변경 처리 상태',  # 1215
    'PRICE_APPLY_END_CHANGE_FAILURE_REASON': '종료 변경 반영하지 않은 사유',  # 1216
    'STYLE_DISPLAY_SCOPE': '상품 표시 내용 범위',  # 1218
    'CATEGORY_STOP_REASON': '관리 분류 사용 중지 사유',  # 1221
    'SHIPMENT_HOLD_REASON': '출고 보류 사유',  # 1246
    'SHIPMENT_REQUEST_ITEM_TARGET_TYPE': '출고 요청 상품 대상 유형',  # 1249
    'SHIPMENT_OUT_OF_STOCK_REASON': '최근 결품 사유',  # 1251
    'SHIPMENT_WAYBILL_STATUS': '운송장 상태',  # 1256
    'DELIVERY_HANDOVER_METHOD': '수령 방법',  # 1257
    'PACK_VERIFICATION_METHOD': '박스 포장 확인 방식',  # 1258
    'SHIPMENT_WAYBILL_MANUAL_CHECK_REASON': '운송장 예외 수동 처리 사유',  # 1260
    'SHIPMENT_HISTORY_EVENT_TYPE': '출고 이력 사건 유형',  # 1282
    'SHIPMENT_STATUS_CHANGE_REASON': '출고 상태 변경 사유',  # 1283
    'SHIPMENT_STATUS_CORRECTION_TYPE': '출고 상태 정정 유형',  # 1284
    'ORDER_HOLD_REASON': '주문 보류 사유',  # 1323
    'HOLD_RELEASE_REASON': '보류 해제 사유',  # 1324
    'GRADE_POINT_EARN_RESULT': '등급 기본 적립 판정 결과',  # 1330
    'ORDER_ITEM_STATUS_CHANGE_REASON': '주문 상품 상태 변경 사유',  # 1336
    'ORDER_ITEM_STATUS_CORRECTION_TYPE': '주문 상품 상태 정정 유형',  # 1337
    'ORDER_CHANGE_REASON': '주문 변경 사유',  # 1344
    'PAYMENT_MANUAL_CHECK_REASON': '결제 예외 수동 처리 사유',  # 1367
    'EASY_PAY_INNER_METHOD': '간편결제 앱에서 고른 결제 수단',  # 1370
    'PAYMENT_AUTHENTICATION_PROVIDER': '본인 확인 주체',  # 1377
    'PAYMENT_AUTHENTICATION_METHOD': '본인 확인 방식',  # 1378
    'REFUND_EXECUTION_REASON': '결제 취소 사유',  # 1386
    'PAYMENT_REFUND_PROCESS_STATUS': '취소 처리 상태',  # 1387
    'REFUND_MANUAL_CHECK_REASON': '취소 예외 수동 처리 사유',  # 1390
    'PG_CODE_GROUP': 'PG 코드 대응 그룹',  # 1413
    'WEBHOOK_FAILURE_STAGE': '웹훅 실패 단계',  # 1419
    'COLOR_LIGHTNESS_BAND': '표준 컬러 밝기 구간',  # 1442
    'COLOR_SATURATION_BAND': '표준 컬러 채도 구간',  # 1443
    'COLOR_UNDERTONE': '표준 컬러 기조',  # 1444
    'EXTERNAL_COLOR_STANDARD': '외부 색 기준 체계',  # 1446
    'STOCK_GRADE': '재고 등급 (ABC)',  # 1461
    'STOCK_COMMITMENT_RELEASE_REASON': '재고 확보 해제 사유',  # 1473
    'STOCK_RECONCILIATION_BUCKET': '재고 대사 비교 수량 구분',  # 1483
    'STOCK_RECONCILIATION_TARGET': '재고 대사 대상 종류',  # 1484
    'STOCK_RECONCILIATION_SCOPE': '재고 대사 비교 범위',  # 1485
    'STOCK_RECONCILIATION_RUN_STATUS': '재고 대사 실행 상태',  # 1486
    'STOCK_RECONCILIATION_RUN_OUTCOME': '재고 대사 결과',  # 1487
    'STOCK_RECONCILIATION_EXECUTION_TRIGGER': '재고 대사 실행 계기',  # 1488
    'STOCK_RECONCILIATION_FAILURE_REASON': '재고 대사 실패 사유',  # 1489
    'WAREHOUSE_LOCATION_STOP_REASON': '로케이션 사용 중지 사유',  # 1523
    'ADMIN_LOCK_REASON': '관리자 계정 잠금 사유',  # 1562
    'ADMIN_SESSION_END_REASON': '관리자 세션 종료 사유',  # 1563
    'ADMIN_SCOPE_TYPE': '관리자 담당 범위 유형',  # 1566
    'ACCESS_RIGHT_CHANGE_TYPE': '권한 변경 사건 유형',  # 1567
    'ACCESS_RIGHT_CHANGE_REASON': '권한 변경 사유',  # 1568
    'PII_ARCHIVE_REASON': '개인정보 분리 보관 사유',  # 1589
    'VERIFICATION_PURPOSE': '인증번호 목적',  # 1592
    'BATCH_MONITOR_ALERT_REASON': '배치 감시 알림 사유',  # 1622
    'NOTIFICATION_SUPPRESSION_REASON': '알림 발송 제외 사유',  # 1644
    'NOTIFICATION_BUSINESS_REF_TYPE': '알림 업무 참조 유형',  # 1647
    'NOTIFICATION_TEMPLATE_APPROVAL_STATUS': '알림 템플릿 승인 상태',  # 1648
}


def ko(gc, default):
    return GROUP_KO.get(gc, default)


def pin(G, i):
    """그룹 튜플 목록에서 i번째 칸(한글 이름)을 고정 값으로 바꾼다"""
    return [x[:i] + (GROUP_KO[x[0]],) + x[i + 1:] if x[0] in GROUP_KO else x for x in G]
