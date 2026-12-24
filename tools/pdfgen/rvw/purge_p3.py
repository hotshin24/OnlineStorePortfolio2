"""상품평 6개 표를 주문 10년 삭제(ORD_TEN_YEAR_PURGE_ONE)에 넣는 단계 (PM-421 A, 순서는 17번의 초안). 2번의 ddl/next/purge.py가 STEPS에 옮긴다.
사진 파일은 DB가 지울 수 없다. 앱의 리뷰 정리 작업(PRM_REVIEW_PURGE)이 파일과 사진 행을 먼저 지우고, 사진 행이 남아 있으면 그 주문을 건너뛴다.
끝나지 않은 일(처리 전 신고, 결과를 내지 않은 이의, 진행 중인 권리침해 임시조치)이 있으면 지우지 않는다 (대기-37 답의 조건: 미종결 업무가 있는 기록은 파기하지 않음).
숨김이 진행 중인 것만으로는 막지 않는다: 이의가 없는 숨김은 끝나는 때가 없어 주문이 영영 남는다."""
_MINE = 'SELECT r.REVIEW_ID FROM PRM_REVIEW r JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = r.ORDER_ITEM_ID WHERE i.ORDER_ID = p_order'
STEPS = [
 ('상품평 사진이나 끝나지 않은 심사가 남으면 건너뜀', 'SKIP', '3차', 'PM-421 A, PM-434 A', f"""
  IF EXISTS (SELECT 1 FROM PRM_REVIEW_MEDIA m WHERE m.REVIEW_ID IN ({_MINE})) THEN LEAVE one; END IF;
  IF EXISTS (SELECT 1 FROM PRM_REVIEW_REPORT x WHERE x.REPORT_RESULT_CD = 'PENDING' AND x.REVIEW_ID IN ({_MINE})) THEN LEAVE one; END IF;
  IF EXISTS (SELECT 1 FROM PRM_REVIEW_MODERATION d WHERE d.MODERATION_STATUS_CD = 'ACTIVE' AND ((d.OBJECTION_AT IS NOT NULL AND d.OBJECTION_RESULT_CD IS NULL) OR d.HIDDEN_REASON_CD = 'RIGHTS_INFRINGEMENT_TEMP')
               AND d.REVIEW_ID IN ({_MINE})) THEN LEAVE one; END IF;
""", ('PRM_REVIEW_PURGE',)),
 ('상품평·신고·도움돼요·노출 제한·작성 당시 사본', 'BEFORE_ORDER', '3차', 'PM-421 A, PM-140 A', """
  -- 리뷰와 노출 제한이 서로 가리킨다. 파기 중으로 바꾸며 지금 노출 제한을 비워야 CHECK와 FK에 걸리지 않는다
  UPDATE PRM_REVIEW r JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = r.ORDER_ITEM_ID
     SET r.REVIEW_STATUS_CD = 'PURGING', r.PURGE_STARTED_AT = NOW(6), r.STATUS_CHANGED_AT = NOW(6), r.CURRENT_REVIEW_MODERATION_ID = NULL,
         r.UPDATED_BY_TYPE_CD = 'BATCH', r.UPDATED_BY = 'ORD_TEN_YEAR_PURGE', r.UPDATED_AT = NOW(6)
   WHERE i.ORDER_ID = p_order;
""" + ''.join(f'  DELETE x FROM {t} x JOIN PRM_REVIEW r ON r.REVIEW_ID = x.REVIEW_ID JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = r.ORDER_ITEM_ID WHERE i.ORDER_ID = p_order;\n'
              for t in ('PRM_REVIEW_REPORT', 'PRM_REVIEW_HELPFUL', 'PRM_REVIEW_MODERATION', 'PRM_REVIEW_WRITER_SNAPSHOT'))
  + f"  DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRM_REVIEW' AND TARGET_ROW_ID IN ({_MINE});\n"
  + '  DELETE r FROM PRM_REVIEW r JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = r.ORDER_ITEM_ID WHERE i.ORDER_ID = p_order;\n'),
]
GUARDS = {STEPS[0][0]: {('PRM_REVIEW_MEDIA', 'PRM_REVIEW')}}
