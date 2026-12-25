# 회원 3차에서 먼저 여는 2개의 확정 설계 (C-402 A, 사용자 승인 2026-12-25 08:26): 찜 20(설계 38 가운데 지금 쓰는 칸, 가격 인하 알림 3칸은 C-406 조건부 A로 V307에서 더함), 상품 알림 신청 19. data.py 끝에서 phase2.py 다음에 실행한다.
# 컬럼 그룹 순서는 order.py의 COL_GROUPS와 같다. SQL은 `python3 tools/pdfgen/util/p2_sql.py cols`가 ddl/next/sql_cols.py로 옮긴다.
# 재입고(R-1~R-9)와 발매(C-249 A)로 나눴던 두 테이블을 하나로 합쳤다. 신청부터 삭제까지 하는 일이 같고, 대상의 단위(사이즈 / 컬러)만 다르다.
T[:] = [t for t in T if t['t'] not in ('MBR_RESTOCK_NOTIFICATION_REQUEST', 'MBR_LAUNCH_NOTIFICATION_REQUEST')]
_w3 = next(t for t in T if t['t'] == 'MBR_WISHLIST_ITEM')
_w3['cols'] = [('PRICE_DROP_NOTIFICATION_CLICKED_AT',) + c[1:] if c[0] == 'PRICE_DROP_NOTICE_CLICKED_AT' else c for c in _w3['cols']]   # 같은 묶음의 낱말 NOTIFICATION에 맞춤
# 찜의 설계 38칸은 그대로다. 그 가운데 18칸은 희망가와 알림 누름(2), 분석 도구(찜 이후 행동 6), 구매 예측(10)이 있어야 쓰이므로 그 기능을 여는 V 파일에서 더한다 (CL-201 A 조건 8: 쓰임이 없는 칸을 두지 않는다)
_NOW3 = ['WISHLIST_ITEM_ID', 'MEMBER_ID', 'STYLE_COLOR_ID', 'WISHLISTED_AT', 'WISHLIST_SOURCE_CD', 'WISHLIST_CHANNEL_CD', 'GUEST_IMPORTED_YN', 'SOURCE_EXHIBITION_ID', 'PREFERRED_SKU_ID', 'WISHLISTED_SALE_PRICE_AMT', 'WISHLISTED_PRICE_HIST_ID',
         'PRICE_DROP_NOTIFICATION_YN', 'PRICE_DROP_NOTIFIED_AT', 'PRICE_DROP_NOTIFIED_PRICE_AMT']
WISHLIST_LATER = [c for c in _w3['cols'] if c[0] not in _NOW3]; assert len(WISHLIST_LATER) == 18
_w3['cols'] = [c for c in _w3['cols'] if c[0] in _NOW3]; _w3.update(ko='회원 위시리스트 상품 (스타일 × 컬러)', en='Member Wishlist Item (Style by Color)')
_BY2 = {t['t']: t for t in T}
def _fk3(tn, n, cols, parent, pcols, s): return (f'FK `FK_{tn}_{n}` ({cols}) → `{parent}` ({pcols}) {s}', [('FK', f'FK_{tn}_{n}', cols, parent, pcols)])
X = 'MBR_WISHLIST_ITEM'
_p2(X, 20, 'C-402 A, C-406 조건부 A', [
 ('식별·등록', ['WISHLIST_ITEM_ID', 'MEMBER_ID', {'n': 'STYLE_COLOR_ID', 'cons': 'FK → `PRD_STYLE_COLOR`, UK, 복합 FK'}, 'WISHLISTED_AT', 'WISHLIST_SOURCE_CD', 'WISHLIST_CHANNEL_CD', 'GUEST_IMPORTED_YN', 'SOURCE_EXHIBITION_ID',
             {'n': 'PREFERRED_SKU_ID', 'cons': '복합 FK'}]),
 ('찜 당시 가격', ['WISHLISTED_SALE_PRICE_AMT', 'WISHLISTED_PRICE_HIST_ID']),
 ('가격 인하 알림', [{'n': 'PRICE_DROP_NOTIFICATION_YN', 'dflt': "'N'", 'desc': '이 상품의 값이 내리면 받겠다고 회원이 켠 것만 Y. 회원 설정의 찜 가격 인하 알림과 광고 수신 동의가 함께 있어야 보낸다. 철회하면 N이고 아직 보내지 않은 알림을 함께 거둔다 (C-406 조건부 A).'},
   {'n': 'PRICE_DROP_NOTIFIED_AT', 'desc': '알림 결과를 반영할 때 적는다. 도달 결과가 없으면 업체가 접수한 때다 (C-265 A, 알림 NT-19 A). 보내기 전의 중복은 알림의 키(찜 번호와 판매가)가 막는다.'},
   {'n': 'PRICE_DROP_NOTIFIED_PRICE_AMT', 'desc': '마지막으로 보낸 알림에 적은 판매가. 위의 때와 함께 적는다. 다음 알림은 이 값보다 더 내렸을 때만 만든다. 그래서 값이 올랐다가 같은 값으로 돌아와도 다시 보내지 않는다 (C-214 A). 끄고 다시 켜도 지우지 않는다.'}])],
 [_ck2(X, 'PRICE_DROP_NOTIFIED', '알린 때와 알린 값은 함께', '(PRICE_DROP_NOTIFIED_AT IS NULL) = (PRICE_DROP_NOTIFIED_PRICE_AMT IS NULL)')],
 [_ix2(X, 'MEMBER_ID_STYLE_COLOR_ID', 'MEMBER_ID, STYLE_COLOR_ID', '(회원당 한 번만 찜, C-212 A)', True), _ix2(X, 'MEMBER_ID_WISHLISTED_AT', 'MEMBER_ID, WISHLISTED_AT', '(내 찜 목록)'), _ix2(X, 'STYLE_COLOR_ID', 'STYLE_COLOR_ID', '(FK, 가격 인하 대상)'),
  _ix2(X, 'PREFERRED_SKU_ID', 'PREFERRED_SKU_ID, STYLE_COLOR_ID', '(복합 FK)'), _ix2(X, 'WISHLISTED_PRICE_HIST_ID', 'WISHLISTED_PRICE_HIST_ID', '(FK)'), _ix2(X, 'SOURCE_EXHIBITION_ID', 'SOURCE_EXHIBITION_ID', '(FK, 기획전 삭제 때 칸 비움, C-279 A)'),
  _fk3(X, 'PREFERRED_SKU', 'PREFERRED_SKU_ID, STYLE_COLOR_ID', 'PRD_SKU', 'SKU_ID, STYLE_COLOR_ID', '(복합 FK, 다른 컬러의 사이즈를 막음, C-215 A, 상품 PC-347 A)')],
 '회원이 찜한 상품. 단위는 스타일 × 컬러이고 회원당 한 번 (23-2 B, C-212 A). 관심 사이즈와 찜할 때 가격을 함께 둔다. 예: 회원 1이 코트 크림을 찜하고 관심 사이즈 M을 고름. '
 '희망가, 알림 누름, 찜 이후 행동, 구매 예측 칸 18개는 만들지 않았다. 분석 도구를 열 때 더한다 (C-210 A, C-214 A).')

X = 'MBR_PRODUCT_NOTIFICATION_REQUEST'
T.insert(T.index(_w3) + 1, dict(t=X, ko='회원 상품 알림 신청 (재입고·발매)', en='Member Product Notification Request (Restock and Launch)', desc='', basis='상품 결정 36 B, 상품 R-1~R-9, C-249 A, C-250 A, 주문 OC-51 B', pk='대리 PK `AUTO_INCREMENT` + 함수 UK', cache='-',
  delete='물리 삭제 (회원 소유 목록). 회원 취소, 단종, 휴면 전환, 탈퇴 확정 때 바로. 나머지는 `DELETE_DUE_AT`이 지나면 매일 배치', part='없음', keep='보낸 뒤 30일 (R-1 B). 보내지 않은 재입고 신청은 신청 뒤 90일 (R-3 B), 발매 신청은 판매 시작 뒤 30일 (C-249 A)', ldel=False, pii=False, cols=[], idx=[], check=[]))
_BY2 = {t['t']: t for t in T}
_p2(X, 19, 'C-402 A', [
 ('대상', [('PRODUCT_NOTIFICATION_REQUEST_ID', '상품 알림 신청 고유 식별 번호', 'Product Notification Request Unique Identifier', ID, 'N', '', 'PK', '발송 기록의 업무 참조와 중복 방지 키가 이 번호를 쓴다.'),
         ('MEMBER_ID', '신청 회원 식별 번호', 'Requesting Member Identifier', ID, 'N', '', 'FK → `MBR_MEMBER`', '회원당 재입고 신청은 정책값 `RESTOCK_REQUEST_MAX_COUNT`(50개)까지. 회원 행을 잠그고 센다 (R-4 B).'),
         _cd2('NOTIFICATION_REQUEST_TYPE_CD', '알림 신청 유형 코드', 'Notification Request Type Code', '재입고, 발매 (C-402 A).'),
         ('STYLE_COLOR_ID', '신청 스타일 컬러 식별 번호', 'Requested Style Color Identifier', ID, 'N', '', 'FK → `PRD_STYLE_COLOR`', '발매는 컬러 단위다. 블랙만 먼저 열려도 카멜 신청자에게는 보내지 않는다 (C-249 A). 재입고도 사이즈의 컬러를 채운다.'),
         ('SKU_ID', '신청 사이즈(SKU) 식별 번호', 'Requested SKU Identifier', ID, 'Y', '', '복합 FK', '재입고면 필수, 발매면 NULL (CK). 다른 컬러의 사이즈는 DB가 막는다.')]),
 ('신청', [('REQUESTED_AT', '신청 일시', 'Requested At', TS, 'N', 'CURRENT_TIMESTAMP(6)', '', '보내는 순서의 기준 (R-5 B). 보낸 뒤 다시 신청하면 같은 행을 지금 시각의 대기로 되돌린다 (R-8 A).'),
         _cd2('REQUEST_SOURCE_CD', '신청 경로 코드', 'Request Source Code', '마지막으로 신청한 화면 (주문 OC-51 B, OC-53 A).')]),
 ('발송', [_cd2('REQUEST_STATUS_CD', '신청 처리 상태 코드', 'Request Status Code', '대기, 발송 요청, 발송 완료, 실패. 대기인 행만 `FOR UPDATE SKIP LOCKED`로 잡아 같은 트랜잭션에서 알림 행을 만들고 발송 요청으로 바꾼다. 그래서 입고가 겹쳐도 한 신청에 한 번만 보낸다 (C-402 A 조건).', n=20, d="'WAITING'"),
         _ts2('STATUS_CHANGED_AT', '상태 변경 일시', 'Status Changed At', '발송 요청에서 멈춘 행을 찾는다.', 'N'),
         ('SOURCE_STOCK_LEDGER_ID', '발송 근거 재고 원장 식별 번호', 'Source Stock Ledger Identifier', ID, 'Y', '', 'CK (테이블 수준)', '값 참조. 어느 입고 때문에 보냈는지. 그 입고 수량 × `RESTOCK_SEND_MULTIPLIER`(5배)까지 보냈는지 이 칸으로 센다 (R-5 B). 재입고에만 있다 (CK).'),
         ('NOTIFICATION_SEND_ID', '알림 발송 식별 번호', 'Notification Send Identifier', ID, 'Y', '', 'CK (테이블 수준)', '값 참조. 결과를 반영할 때 이 번호가 같은 행만 고친다. 늦게 온 옛 결과가 새 신청을 "보냄"으로 바꾸지 못한다.'),
         _ts2('NOTIFICATION_SENT_AT', '알림 발송 일시', 'Notification Sent At', '알림 도메인이 성공을 확인한 시각 (C-265 A).', ck='CK (테이블 수준)')]),
 ('정리', [_ts2('DELETE_DUE_AT', '삭제 예정 일시', 'Delete Due At', '이 시각이 지나면 매일 배치가 지운다. 판매 시작일이 정해지지 않은 발매 대기 신청만 NULL일 수 있다 (CK).', ck='CK (테이블 수준)')])],
 [_ck2(X, 'SKU', '재입고 ⇔ `SKU_ID` NOT NULL (C-402 A)', "(NOTIFICATION_REQUEST_TYPE_CD = 'RESTOCK') = (SKU_ID IS NOT NULL)"),
  _ck2(X, 'SEND', '대기 ⇔ `NOTIFICATION_SEND_ID` NULL', "(REQUEST_STATUS_CD = 'WAITING') = (NOTIFICATION_SEND_ID IS NULL)"),
  _ck2(X, 'SENT', '발송 완료 ⇔ `NOTIFICATION_SENT_AT` NOT NULL', "(REQUEST_STATUS_CD = 'SENT') = (NOTIFICATION_SENT_AT IS NOT NULL)"),
  _ck2(X, 'LEDGER', '재입고이고 대기가 아니다 ⇔ `SOURCE_STOCK_LEDGER_ID` NOT NULL (R-5 B)', "(NOTIFICATION_REQUEST_TYPE_CD = 'RESTOCK' AND REQUEST_STATUS_CD <> 'WAITING') = (SOURCE_STOCK_LEDGER_ID IS NOT NULL)"),
  _ck2(X, 'DELETE_DUE', '`DELETE_DUE_AT`은 발매 대기일 때만 NULL', "DELETE_DUE_AT IS NOT NULL OR (NOTIFICATION_REQUEST_TYPE_CD = 'LAUNCH' AND REQUEST_STATUS_CD = 'WAITING')")],
 [_ix2(X, 'TARGET', 'MEMBER_ID, NOTIFICATION_REQUEST_TYPE_CD, STYLE_COLOR_ID, (COALESCE(SKU_ID, 0))', '(같은 대상은 한 번만 신청, 함수 UK)', True),
  _ix2(X, 'SKU_STATUS', 'SKU_ID, STYLE_COLOR_ID, REQUEST_STATUS_CD, REQUESTED_AT', '(복합 FK, 재입고 발송 순서)'), _ix2(X, 'COLOR_STATUS', 'STYLE_COLOR_ID, NOTIFICATION_REQUEST_TYPE_CD, REQUEST_STATUS_CD, REQUESTED_AT', '(FK, 발매 발송 순서)'),
  _ix2(X, 'LEDGER', 'SOURCE_STOCK_LEDGER_ID', '(입고 건마다 보낸 수)'), _ix2(X, 'DELETE_DUE_AT', 'DELETE_DUE_AT', '(정리)'), _ix2(X, 'STATUS_CHANGED', 'REQUEST_STATUS_CD, STATUS_CHANGED_AT', '(멈춘 발송 찾기)'),
  _fk3(X, 'SKU', 'SKU_ID, STYLE_COLOR_ID', 'PRD_SKU', 'SKU_ID, STYLE_COLOR_ID', '(복합 FK, 상품 PC-347 A)')],
 '품절 사이즈의 재입고 알림과 발매 전 컬러의 발매 알림 신청 1건 = 1행 (C-402 A). 신청이 곧 받겠다는 뜻이고 취소하면 행을 지운다. 종류별로 한 번에 끄는 설정은 회원 개인 설정을 열 때 함께 본다 (R-2 B, C-250 A). '
 '쓰는 곳이 없는 칸을 넣지 않아 19칸이다 (신청 횟수, 클릭 일시, 첫 주문 일시, 배치 실행 번호, 판매 채널을 뺌, CL-201 A 조건 8). 예: 회원 1이 코트 크림 M의 재입고를 신청, 회원 2가 네이비 코트의 발매를 신청.')

CODES['NOTIFICATION_REQUEST_TYPE_CD'] = [('RESTOCK', '재입고', 'Restock', '품절 사이즈가 다시 들어오면', 1), ('LAUNCH', '발매', 'Launch', '그 컬러의 판매가 시작되면', 2)]
CODES['REQUEST_STATUS_CD'] = [('WAITING', '대기', 'Waiting', '아직 보내지 않음', 1), ('SEND_REQUESTED', '발송 요청', 'Send Requested', '알림 행을 만들고 결과를 기다림', 2), ('SENT', '발송 완료', 'Sent', '', 3), ('FAILED', '실패', 'Failed', '모든 채널이 실패. 다시 신청하면 대기로', 4)]
