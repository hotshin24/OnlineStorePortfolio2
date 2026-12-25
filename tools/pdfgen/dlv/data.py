# 배송 도메인 테이블·컬럼 정의 (제안, 확정 전)
# 근거: 배송 결정 (2026-11-26, 대화로 결정. 전제·축 7개, 테이블 T-1~T-7, 컬럼 DC-1~DC-222, DC-64~DC-83은 2026-12-02, DC-84~DC-114는 2026-12-03, DC-115~DC-167은 2026-12-04, DC-168~DC-190은 2026-12-05, DC-191은 2026-12-06)과 `docs/pdf/설계패턴/배송도메인_설계패턴_81.pdf`의 세부 번호.
# 결정 기록은 dlv/col_review.py. 테이블 이름은 모두 후보다.
# 2026-12-03 DC-84 재확인 B~DC-96 C: 회수를 출고 테이블에서 떼어 회수 전용 테이블 8개(2차)로 나눴다 (2-1 B 변경). 출고 쪽 물리명은 그대로다 (DC-87 A).
# 2026-12-04 DC-140~DC-147: 출고 요청·출고 상태 이력에 사건 유형·처리 사유, 반영 직후 행 버전 UK, 겹친 보류의 해제 연결·해제 사유·남은 보류 수(출고 요청 `ACTIVE_HOLD_CNT`), 원인 연결 8개, 정정 행, 판정 수량 사본 6개. 회수 상태 이력에 보류·수량 사본을 뺀 나머지.
# 2026-12-04 DC-148~DC-154 (무결성 검토): 출발·보류 잠금 순서(주문 → 출고 요청 → 출고), 보류 CK 양방향, 남은 출고 수량은 창고 작업 수량(완료 판정은 DC-50 A), 상태 이력 판정 수량 필수·비움 CK, 배송 완료 뒤 미수령 확정 때 다시 판정(운송장 예외 사유 1개), 송장번호 이름 잠금, 회수 접수 수량 정의.
# 2026-12-04 DC-155~DC-158: 담은 내용을 고치면 포장 확인을 비움, 미수령 확정은 주문 상품 상세를 먼저 잠금, 회수 접수 수량은 실패 트랜잭션에서 줄임, 송장번호 잠금 결과 확인·잠금 읽기.
# 2026-12-04 DC-159~DC-161: 미수령 확정 잠금 순서를 주문 → 주문 상품 상세 → 배송으로, 미수령이 줄어도 배송 완료를 다시 판정, 주문에 넘기는 판정값을 정책명세에 적음.
# 2026-12-04 DC-162: 운송장 상품에 직전 확정 미수령 수량을 두어 주문 매일 검증이 미수령 증감을 대조함 (컬럼 1개).
# 2026-12-04 DC-163: 미수령 확정 대조 기준을 주문 이력 기록 일시로(처리 시각 하나를 두 곳에), 되돌림은 증감·복귀는 감소와 판정 수량을 대조.
# 2026-12-04 DC-164 (재확인 A): 미수령 증감은 주문 이력 재확정 근거 줄(OC-313 A)과 확정 일시 사본으로 대조, 배송 완료 일시는 판정 근거 운송장.
# 2026-12-04 DC-132~DC-139: 출고·회수 추적 이벤트에 중복 방지 키(UK 바꿈)·수신 경로·중복 수신, 상태 반영 판정, 정정 대상 구분·조치·무효 표시, 배송(회수) 실패 사유·차수·재배송 일자, 위치 코드, 수령 방법·인도 증빙(운송장에 증빙 복사)을 더했다.
# 2026-12-04 DC-123~DC-129: 운송장 상품의 재발송 캐시를 근거별 3개로(훼손 대체 재발송 수량), 캐시는 결품·취소를 뺀 살아 있는 수량, 훼손 원인 코드 분리, 창고에서 찾은 포장 누락분 출고 되돌림, 반송 수량 확정 4개, 재발송 대신 취소 수량, 보류 사유 원래 박스 인도 확인.
# 2026-12-04 DC-115~DC-122: 출고에 출발 전 취소(상태·요청·확정·사유), 종결 일시와 분실·혼합 종결 상태, 운송장 결과 수 캐시 4개, 배송지 버전(운송장 송장 배송지 버전), 출고 확정 무효, 예외 수동 처리, 상태 변경 일시를 더했다.
# 2026-12-03 DC-106~DC-114: 출고 요청 상품에 재발송 근거, 포장 수량 합계, 결품 횟수·최근 결품, 취소 대기, 최근 줄 취소, 행 버전, 남은 출고 수량(가상)과 중복 줄 함수 UK 3개를 더했다.
# 2026-12-03 DC-103 C·재확인 B, DC-104 A, DC-105 A: 출고 운송장 상품에 재발송 수량 캐시 2개, 반송 입고 수량, 미수령·훼손 원인 사고 FK를 더했다.
# 2026-12-03 DC-97~DC-102 (DB 전환 MySQL 배송 적용): 한글 컬럼 23개 ÷ 3, 상태 이력 파티션 없앰(FK 유지), 추적 이벤트 파티션 키를 발생 일시로·운송장 FK 제거·함수 UK, 파티션 테이블 복합 PK.
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
# 테이블의 cols는 [(컬럼 그룹 이름, [컬럼...]), ...] 순서 그대로가 규칙 8 순서다 (8-C A: 그룹도 중요도 순).
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
AMT = 'DECIMAL(15,0)'
QTY = 'INT'

def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

def fk(p, ko, en, target, null='N', extra='', desc=''):
    return (p, ko, en, ID, null, '', f'FK → `{target}`' + (', ' + extra if extra else ''), desc)

def ref(p, ko, en, null='Y', desc=''):
    # FK를 걸지 않는 다른 도메인 식별자 (값 참조 + 매일 검증, 5-1 B)
    return (p, ko, en, ID, null, '', 'IX (FK 없음)', desc)

def amt(p, ko, en, desc='', null='N', d='0', ck='CK (>= 0)'):
    return (p, ko, en, AMT, null, d, ck, desc)

def qty(p, ko, en, desc='', d='0', ck='CK (>= 0)'):
    return (p, ko, en, QTY, 'N', d, ck, desc)

def cd(p, ko, en, null='N', desc='', n=20, ck='CK (값 목록)'):
    return (p, ko, en, f'VARCHAR({n})', null, '', ck, desc)

def rowver(ko='행 버전 (낙관적 잠금)'):  # 1차 테이블은 '행 버전' (명명 NS-93 표준, 2차 회수 테이블은 그 차수 때)
    return ('ROW_VER',ko,'Row Version (Optimistic Lock)','BIGINT','N','0','CK (>= 0)',
            '갱신할 때마다 1 늘린다. `WHERE ROW_VER = :읽은 값`으로 갱신해 0건이면 다시 읽는다 (세부 5-10).')

T = []
def table(**kw):
    kw.setdefault('idx', []); kw.setdefault('check', []); kw.setdefault('pii', False); kw.setdefault('ldel', False)
    T.append(kw)

VENDOR = 'SYS_EXTERNAL_VENDOR'
CORE_DEL = ('삭제하지 않음 (거래 기록). 보존 기간이 지난 행을 일 배치가 나눠서 DELETE한다 (DC-28 A, 선행 11). '
            '자식(운송장 상품 → 운송장 → 출고, 요청 상품 → 요청) 순서로 지운다. 회수 테이블도 같은 순서다')
CORE_PART = ('없음 (DC-28 A). 배송 테이블끼리 FK가 있어 행 단위로 지운다. '
             'MySQL 파티션 테이블은 FK를 걸 수도 받을 수도 없다 (MY-7 A)')
CORE_KEEP = ('행: 이 요청이 만든 출고가 모두 지워진 뒤 지운다. 출고 없이 취소된 요청은 취소 일시 `CANCELED_AT` + 5년이 지나면 일 배치가 지운다. '
             '요청 행의 개인정보는 비주문 출고 받는 사람 암호문뿐이고 첫 송장을 받거나 취소하면 바로 비운다 (DC-173 A, DC-234 A). 비주문 출고(협찬, 임직원 샘플, 보상품, 기타)는 재고 원장과 같은 때까지 둔다 (DC-229 A)')

# =========================================================== 1. 출고 요청
table(t='DLV_SHIPMENT_REQUEST', ko='출고 요청 (창고에서 보낼 것)', en='Shipment Request',
 desc='창고에서 고객에게 보내야 할 것 1건. 결제 완료, 교환 재발송, 사고·반송·출고 누락 재발송, 수선 재발송, 비주문 출고(협찬·샘플·보상품) 때 만든다. 주문 1건에 1건이 기본이고, 예약 상품과 서비스 유형이 다른 상품은 따로 만든다 (DC-23 A). '
      '회수(고객 → 창고)는 회수 요청 `DLV_PICKUP_REQUEST`에 따로 둔다 (DC-84 재확인 B, 2-1 B 변경). 주문·클레임 ID는 FK 없이 값으로 가리킨다 (5-1 B). 개인정보는 비주문 출고의 받는 사람 암호문뿐이다 (DC-234 A).',
 basis='1-1 B, 2-1 B(DC-84로 변경), 3-3 C, 5-1 B, T-4 A, DC-66 A, DC-1 B~DC-5 A, DC-23 A, DC-25 A, DC-28 A, DC-29 A~DC-31 A, DC-33 A~DC-35 B, DC-37 A, DC-39 B~DC-45 A, DC-49 A~DC-58 A, DC-84 재확인 B, DC-91 A, DC-92 A, DC-93 A, 주문 1-5 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep=CORE_KEEP,
 cols=[
 ('식별', [
  ('SHIPMENT_REQUEST_ID','출고 요청 ID','Shipment Request Unique Identifier',ID,'N','','PK',
   '요청에는 업무 번호를 두지 않는다. 창고와 고객센터는 출고 번호, 주문번호, 송장번호로 부른다 (DC-1 B).'),
  cd('SHIPMENT_REQUEST_REASON_CD','출고 요청 원인 코드','Shipment Request Reason Code',n=30,
     desc='출고 원인 7개. 회수 원인 3개(반품·교환·수선 회수)는 회수 요청 `PICKUP_REASON_CD`로 옮겼고, 출고·회수 구분 코드 `SHIP_PICKUP_TYPE_CD`는 이 테이블에서 뺐다 (DC-91 A). '
          '수령 거절 등의 반송은 회수가 아니라 출고의 상태다 (세부 2-8). 요청 대상(주문·클레임·재발송 근거·비주문)은 DC-44 C로 식별 그룹에 합쳤다.'),
  ('SHIPMENT_REQUEST_KEY_VAL','출고 요청 중복 방지 키','Shipment Request Creation Idempotency Key Value','VARCHAR(100)','N','','UK',
   '요청을 만드는 쪽이 원인 + 원천 ID + 분할 구분으로 만든 값 (예: `ORDER:{주문 ID}:{배송 서비스 유형}:{약정 공급 일자 yyyyMMdd 또는 NONE}`, `CLAIM:{클레임 ID}:{구분}`, `ACCIDENT:{사고 ID}`, `NON_ORDER:{발급 값}`). '
   '결제 완료 처리·클레임 접수·사고 재발송이 재시도돼도 같은 요청이 두 번 생기지 않게 한다 (DC-31 A, 주문 3-3 A와 같은 방식). '
   '반송 재발송은 `RETURNED:{운송장 ID}`, 출고 누락 재발송은 `MISSING:{운송장 ID}:{순번}`, 사은품 후속 발송은 `FREEBIE:{주문 ID}:{순번}`(2차, DC-227 A). 같은 키로 다시 오면 기존 요청을 돌려준다. 주문 키의 분할 구분은 배송 서비스 유형과 약정 공급 일자(없으면 `NONE`)이고, 같은 키의 주문 상품 줄끼리 요청 1건이다. 예: 주문 501의 일반 니트 2장은 `ORDER:501:STANDARD:NONE`, 12-20 공급 예약 코트 1장은 `ORDER:501:STANDARD:20261220` (구현 IM-64 B, DC-201 A).'),
  ref('ORDER_ID','대상 주문 ID','Target Order Identifier','Y',
      '교환·사고 재발송도 원래 주문을 채운다. 회수 요청도 같은 규칙이다(`DLV_PICKUP_REQUEST`). 비주문 출고만 NULL이고 다른 원인은 NOT NULL (CK, DC-40 A). 매일 검증 배치가 주문에 없는 값을 찾는다 (5-1 B).'),
  ref('CLAIM_ID','대상 클레임 ID','Target Claim Identifier',
      desc='클레임 `CLM_CLAIM`(이름 후보) 값 참조, FK 없음 (클레임 CL-39 A, DC-194 A). 교환 재발송·수선 재발송이면 NOT NULL, 주문이면 NULL (CK).'),
  fk('SOURCE_WAYBILL_ACCIDENT_ID','재발송 원인 배송 사고 ID','Source Delivery Accident Identifier for Reshipment','DLV_WAYBILL_ACCIDENT','Y','',
     '원인이 사고 재발송이면 NOT NULL, 다른 원인이면 NULL (CK). 배송 안의 FK라 걸 수 있다 (5-1 B).'),
  fk('SOURCE_SHIPMENT_WAYBILL_ID','재발송 원인 출고 운송장 ID','Source Waybill Identifier for Reshipment (Returned / Missing Item)','DLV_SHIPMENT_WAYBILL','Y','',
     '원인이 반송 재발송·출고 누락 재발송이면 NOT NULL, 다른 원인이면 NULL (CK). 반송 재발송은 반송 완료(`COURIER_RETURNED`)된 박스, 출고 누락 재발송은 상품이 빠진 박스를 가리킨다 (DC-33 A, DC-37 A, 세부 2-8). '
     '반송과 출고 누락은 택배사 사고가 아니라 사고 행을 만들지 않는다. 반송 재발송 배송비 부담은 주문·클레임이 정한다 (넘김 사항). 출고 누락의 원래 운송장 상품 `PACKED_QTY`는 당시 기록이라 고치지 않는다.'),
  fk('PRECEDING_PICKUP_REQUEST_ID','선행 회수 요청 ID','Preceding Pickup Request Identifier','DLV_PICKUP_REQUEST','Y','',
     '교환 재발송이 기다릴 교환 회수 요청 (DC-34 A). 회수가 창고에 도착한 뒤 출고하면 채우고, 맞교환(회수 전에 먼저 보냄)이면 NULL. '
     '회수 요청이 2차 테이블 `DLV_PICKUP_REQUEST`로 옮겨 FK 대상만 바꿨다. 컬럼과 CK는 1차, FK 제약은 2차 (DC-92 A, 1차-6 A). '
     '원인이 교환 재발송이 아니면 NULL (CK). 가리킨 행이 같은 클레임의 교환 회수인지는 애플리케이션이 검사한다. 맞교환 여부는 클레임 정책 (세부 2-7). 수선 재발송은 수선 완료 때 만들어 쓰지 않는다 (DC-43 B).'),
  cd('NON_ORDER_TYPE_CD','비주문 출고 유형 코드','Non-Order Shipment Type Code','Y',
     desc='협찬, 임직원 샘플, 보상품, 기타. 원인이 비주문 출고이면 NOT NULL, 다른 원인이면 NULL (CK) (DC-42 A). 유형별 출고 수·비용 집계에 쓴다. 값 행 `ATTR1`이 정산 전기 계정(`SETTLEMENT_ACCOUNT` 값)이고, 정산 운임 배분이 출고 운임과 물건값(원가)을 이 계정으로 보낸다 (DC-206 A, 정산 WC-32 A).'),
  ('NON_ORDER_REASON_CN','비주문 출고 사유','Non-Order Shipment Reason Description','VARCHAR(167)','Y','','',
   '어느 캠페인, 누구의 요청으로 보내는지 (예: "12월 겨울 코트 인플루언서 협찬, 마케팅팀 요청"). 매출 없이 재고가 나가는 출고라 정산·재고 감사의 근거가 된다. '
   '원인이 비주문 출고이면 NOT NULL, 다른 원인이면 NULL (CK) (DC-45 A). 집계는 유형 코드로 하고, 받는 사람 개인정보는 적지 않는다.'),
  ref('MEMBER_ID','비주문 출고 수령 회원 ID','Non-Order Shipment Recipient Member Identifier',
      desc='받는 사람이 회원이면 채운다 (인플루언서·임직원 회원, 회원 11). 원인이 비주문 출고가 아니면 NULL (CK). 주문 출고는 주문을 조인해 회원을 찾으므로 두지 않는다 (DC-31 ⑤, DC-42 A).'),
  ('NON_ORDER_RECIPIENT_JSON_ENC','비주문 출고 수령인 정보 암호문','Non-Order Shipment Recipient JSON Ciphertext','VARBINARY(2000)','Y','','',
   '이름, 휴대폰 번호, 우편번호, 도로명·지번 주소, 상세 주소, 수령 장소, 배송 요청을 JSON으로 묶어 통째로 암호화한다. 비주문 출고는 복사할 주문이 없어, 등록부터 창고가 첫 송장을 받을 때까지 여기에 둔다. '
   '첫 송장을 받는 트랜잭션에서 비운다(그 뒤로는 출고 행이 갖고, 출고가 취소·무효가 되어 다시 보낼 때는 마지막 출고 행에서 읽는다). 요청을 취소해도 비운다. 원인이 비주문 출고가 아니거나 상태가 일부 출고·출고 완료·취소이면 NULL (CK) (DC-234 A, 구현 IM-866 A).'),
 ]),
 ('상태', [
  cd('SHIPMENT_REQUEST_STATUS_CD','출고 요청 상태 코드','Shipment Request Status Code',n=30,
     desc='창고 작업 단계(피킹·검수·포장)는 "창고 작업 중" 하나로 두고 세부는 WMS가 갖는다 (DC-2 A). 바뀔 때마다 상태 이력에 남긴다 (T-1 C).'),
  ('REQUESTED_AT','출고 요청 일시','Shipment Requested At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '공급 조치 기록 (전자상거래법 15조 1항). 주문 출고이면 주문 상품 `SHIPMENT_REQUESTED_AT`과 같은 값을 같은 트랜잭션에서 쓴다 (주문 1-5 A).'),
  ('STATUS_CHANGED_AT','마지막 상태 변경 일시','Shipment Request Status Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '상태가 마지막으로 바뀐 시각. 상태 코드와 같은 UPDATE에서 갱신한다. "창고 작업 중 6시간 이상" 같은 정체 감시를 상태 이력 조인 없이 한다 (DC-49 A, 주문 7-7 A와 같은 방식). 같은 시각이 상태 이력에도 남는다.'),
  ('WAREHOUSE_RELEASED_AT','창고 작업 지시 일시','Warehouse Released At',TS,'Y','','',
   'WMS에 작업 지시를 넘긴 시각 (처음 "창고 작업 중"이 된 때). 출고 마감 시각(정책값 `DELIVERY_POLICY.SHIP_CUTOFF_TIME`) 안에 넘겼는지, 결품이 작업 지시 전인지 후인지를 가린다 (DC-49 A). '
   '상태가 창고 작업 중·일부 출고·출고 완료이면 NOT NULL (CK).'),
  ('REQUEST_COMPLETED_AT','출고 요청 완료 일시','Shipment Request Completed At',TS,'Y','','',
   '상태가 출고 완료가 된 시각 (분할 출고면 마지막 출고). 적용 기한 `SHIP_DUE_DT`를 지켰는지 이 행 안에서 판정한다. 상태가 출고 완료이면 NOT NULL, 그 밖에는 NULL (CK) (DC-49 A). '
   '회수에도 쓰려고 붙인 이름이라 회수를 나눈 뒤에도 그대로 둔다. 회수 완료 시각은 회수 요청 `PICKUP_COMPLETED_AT`이다 (DC-84 재확인 B). 취소로 끝나면 `CANCELED_AT`이 종결 시각이다.'),
  ('LEGAL_SHIP_DUE_BASE_DT','법정 출고 기한 기산일','Legal Shipping Deadline Base Date','DATE','Y','','',
   '대금을 받은 날 (전자상거래법 15조 1항). 원인이 주문이면 NOT NULL, 다른 원인이면 NULL (CK) (DC-3 A). 기한·약속 컬럼은 DC-53 B로 상태 그룹에 합쳤고, 요청을 만들 때 정한 뒤 고치지 않는다(약정 공급일 제외).'),
  ('LEGAL_SHIP_DUE_DT','법정 출고 기한','Legal Shipping Deadline Date','DATE','Y','','',
   '기산일 + 3영업일. 요청을 만들 때 영업일 달력으로 계산해 저장하고, 나중에 공휴일을 등록해도 고치지 않는다 (DC-3 A). 원인이 주문이면 NOT NULL (CK).'),
  ('INITIAL_PROMISED_SUPPLY_DT','최초 약정 공급 예정일','Original Agreed Supply Date','DATE','Y','','',
   '처음 약속한 공급일. 약정 공급 일자와 함께 채우고 이후 고치지 않는다. 약정 공급 일자가 NOT NULL이면 NOT NULL (CK) (DC-56 A). 지연 일수를 배송 행만으로 낸다. 예약 상품은 주문 상품 `INITIAL_PROMISED_SUPPLY_DT`와 같은 값이다.'),
  ('CURRENT_PROMISED_SUPPLY_DT','현재 약정 공급 예정일','Agreed Supply Date','DATE','Y','','',
   '예약 상품의 출고 예정일, 선물 주문은 수락일 + 3영업일 (전자상거래법 13조 2항 4호). 있으면 법정 기한 대신 적용한다. 예약 상품은 이 날까지 "출고 가능일 대기" 상태다. 바꿀 때는 주문 상품 `CURRENT_PROMISED_SUPPLY_DT`도 같은 트랜잭션에서 고친다.'),
  cd('PROMISED_SUPPLY_BASIS_CD','약정 공급 근거 코드','Agreed Supply Basis Code','Y',
     desc='약정일이 법정 기한보다 우선하는 근거 (예약 상품 / 선물 수락 / 기타, 전자상거래법 13조 2항 4호). 약정 공급 일자가 NOT NULL이면 NOT NULL, NULL이면 NULL (CK) (DC-57 A). 예약·선물별 지연율을 배송만으로 센다.'),
  ('INTERNAL_SHIP_TARGET_DT','내부 출고 목표일','Internal Shipping Target Date','DATE','Y','','',
   '법정 기한이 없는 요청(교환·사고·반송·출고 누락·수선 재발송, 비주문 출고)의 회사 목표일. 회수 접수 목표는 회수 요청 `INTERNAL_PICKUP_TARGET_DT`. 요청일 + 원인별 N영업일(원인 코드 `ATTR1` 정책값)을 만들 때 계산해 저장하고 고치지 않는다. 비주문 출고는 등록할 때 날짜를 직접 고를 수 있고(오늘 이후), 비우면 3영업일이다 (DC-235 B). '
   '원인이 주문이면 NULL, 다른 원인이면 NOT NULL (CK) (DC-54 A). 법정 기한과 컬럼을 나눠 15조 준수 통계에 섞이지 않게 한다.'),
  ('SHIP_DUE_DT','적용 출고 기한','Applied Shipping Due Date (Generated)','DATE','Y','','생성 컬럼 (STORED)',
   '`GENERATED ALWAYS AS (COALESCE(CURRENT_PROMISED_SUPPLY_DT, LEGAL_SHIP_DUE_DT, INTERNAL_SHIP_TARGET_DT)) STORED`. 인덱스에 쓰므로 STORED다 (MY-10 A). 기한 임박·초과 감시 인덱스에 쓴다 (DC-3 A, DC-54 A, 세부 5-9). 모든 요청이 값을 갖는다.'),
  cd('DELIVERY_SERVICE_TYPE_CD','배송 서비스 유형 코드','Delivery Service Type Code',
     desc='주문 상품 값을 복사한다 (주문 OC-106 A). 유형이 다른 상품은 요청을 나눈다 (DC-23 A). 약정 조건(주문 마감 시각, 약정 일수, 보상 방식)은 공통코드 `ATTR`에 둔다 (DC-4 A).'),
  ('GUARANTEED_ARRIVAL_DT','도착 보장일','Guaranteed Arrival Date','DATE','Y','','',
   '도착 보장이면 NOT NULL, 일반이면 NULL (CK). 건별 약속이라 복사해 둔다 (DC-4 A).'),
  ('GUARANTEE_SHIP_CUTOFF_AT','도착 보장 출고 마감 시각','Guaranteed Arrival Shipping Cutoff At',TS,'Y','','',
   '약정 도착일을 지키려면 이 시각까지 출고해야 하는 시각. 요청을 만들 때 그 당시 정책(`ATTR1` 마감 시각, `ATTR2` 약정 일수)으로 계산해 저장한다. '
   '도착 보장이면 NOT NULL, 일반이면 NULL (CK) (DC-55 A). "도착 보장 위험"은 이 값 < 지금이고 아직 출고 전인 요청이다. 정책이 바뀌어도 지난 건은 그대로다.'),
 ]),
 ('출고 창고', [
  fk('WAREHOUSE_ID','출고 창고 ID','Warehouse Identifier','SCM_WAREHOUSE','N','',
     '출고 센터 1곳(창고 마스터의 고객 출고 가능 여부 Y)만 쓴다. 반품 입고도 출고 센터가 맡는다 (재고 IC-351 B, 회수 요청의 도착 창고). '
     '고객 출고 가능 창고인지는 애플리케이션이 검사한다. 창고 마스터는 1차라 FK를 지금 건다 (마스터라 파티션 문제 없음) (DC-66 A, 3-3 C 변경).'),
 ]),
 ('보류·취소', [
  cd('SHIPMENT_HOLD_REASON_CD','마지막 출고 보류 사유 코드','Shipment Hold Reason Code (Last Hold)','Y',n=30,
     desc='요청을 만든 뒤 생긴 보류 (T-4 A). 풀어도 지우지 않고, 두 사유가 겹치면 마지막 값만 남는다. 보류마다 상태 이력에 적용 행 1개, 해제 행 1개가 남는다 (DC-142 A).'),
  ('HELD_AT','마지막 출고 보류 일시','Held At (Last Hold)',TS,'Y','','','15조 기한을 넘긴 사유를 증명한다 (T-4 A).'),
  ('HOLD_RELEASED_AT','출고 보류 해제 일시','Hold Released At (No Active Hold)',TS,'Y','','',
   'NULL이면 보류 중 (보류 일시가 있을 때). 보류가 여러 개 겹치면 마지막 보류를 풀어 `ACTIVE_HOLD_CNT`가 0이 된 시각이다 (DC-142 A, T-4 A 변경).'),
  ('ACTIVE_HOLD_CNT','진행 중 보류 건수 (캐시)','Active Hold Count','INT','N','0','CK (>= 0)',
   ('걸려 있는 보류 수의 캐시. 보류 적용·해제 이력 행을 쓰는 트랜잭션에서 늘리고 줄인다. 출발 트랜잭션은 묶인 요청 행을 ID 오름차순으로 `FOR UPDATE` 잠근 뒤 출고 행을 잠그고 이 값이 모두 0인지 다시 확인한다. 보류 적용·해제도 이 행을 잠그고 고친다. 잠금 순서는 주문 → 출고 요청 → 출고다 (DC-148 A). '
    '같은 사유가 이미 걸려 있으면 다시 걸지 않는다 (애플리케이션 검사). 걸려 있는 보류 목록은 상태 이력의 보류 적용 행 중 해제 행이 가리키지 않은 것이다 (DC-142 A).')),
  ('CANCELED_AT','출고 요청 취소 일시','Shipment Request Canceled At',TS,'Y','','','상태가 취소이면 NOT NULL (CK).'),
  cd('SHIPMENT_REQUEST_CANCEL_REASON_CD','출고 요청 취소 사유 코드','Shipment Request Cancel Reason Code','Y',n=30,
     desc='상태가 취소이면 NOT NULL (CK).'),
 ]),
 ('공급 곤란·지연 안내', [
  ('SUPPLY_DIFFICULTY_NOTIFIED_AT','공급 곤란 통지 일시','Supply Difficulty Notified At',TS,'Y','','',
   '결품 등으로 공급이 곤란함을 소비자에게 알린 시각 (전자상거래법 15조 2항). 결품 수량은 요청 상품에 둔다.'),
  ('LAST_DELAY_NOTIFIED_AT','마지막 출고 지연 안내 일시','Shipping Delay Noticed At (Last)',TS,'Y','','',
   '적용 기한을 넘길 것 같아 고객에게 진행 상황을 알린 시각 (전자상거래법 15조 3항, DC-25 A). 알림 발송 내용은 알림 도메인.'),
 ]),
 ('예외 수동 처리', [
  cd('REQUEST_MANUAL_CHECK_REASON_CD','출고 요청 예외 수동 처리 사유 코드','Shipment Request Exception Manual Handling Reason Code','Y',n=30,
     desc='자동 흐름으로 끝내지 못해 사람이 봐야 하는 요청 (DC-25 A, 결제 `MANUAL_CHECK_*`와 같은 방식). 다시 대상이 되면 덮어쓰고 이전 처리는 관리자 작업 로그에 남는다. '
          '정렬은 급한 순서의 그룹 순이고 `SYS_CODE`의 `ATTR2`에 그룹(`LEGAL_DEADLINE` 법정 기한, `CUSTOMER_PROMISE` 고객 약속, `EXTERNAL_SYNC` 외부 연동, `OTHER` 기타)을 적는다.'),
  ('MANUAL_CHECK_FLAGGED_AT','예외 수동 처리 대상 표시 일시','Exception Manual Handling Flagged At',TS,'Y','','','사유 코드와 함께 채운다 (CK).'),
  ('MANUAL_CHECK_RESOLVED_AT','예외 수동 처리 완료 일시','Exception Manual Handling Resolved At',TS,'Y','','',
   'NULL이면 미처리 (표시 일시가 있을 때). 처리한 관리자와 내용은 관리자 작업 로그에 남긴다.'),
 ]),
 ('동시 갱신', [rowver('행 버전')]),
 ],
 idx=['UK `SHIPMENT_REQUEST_KEY_VAL` (생성 중복 방지, DC-31 A)', 'UK (`SHIPMENT_REQUEST_ID`, `SHIPMENT_REQUEST_REASON_CD`) (요청 상품의 복합 FK 대상, DC-5 A 후속 A)',
      'IX `ORDER_ID`, `CLAIM_ID` (FK 없는 값 참조, 5-1 B), `WAREHOUSE_ID` (FK, DC-66 A), `SOURCE_WAYBILL_ACCIDENT_ID`, `SOURCE_SHIPMENT_WAYBILL_ID`, `PRECEDING_PICKUP_REQUEST_ID` (FK), `MEMBER_ID` (값 참조)',
      'IX (`SHIPMENT_REQUEST_STATUS_CD`, `SHIP_DUE_DT`) (기한 임박·초과 감시, 세부 5-9)',
      'IX (`SHIPMENT_REQUEST_STATUS_CD`, `STATUS_CHANGED_AT`) (상태 정체 감시, DC-49 A)',
      'IX `IX_DLV_SHIPMENT_REQUEST_MANUAL_CHECK_OPEN` (함수 인덱스 `((CASE WHEN MANUAL_CHECK_FLAGGED_AT IS NOT NULL AND MANUAL_CHECK_RESOLVED_AT IS NULL THEN MANUAL_CHECK_FLAGGED_AT END))`, 예외 처리함)'],
 check=['`CLAIM_ID`: 원인이 교환 재발송·수선 재발송이면 NOT NULL, 주문·사은품 후속 발송이면 NULL (사은품 후속 발송은 DC-227 A), 사고 재발송·반송 재발송·출고 누락 재발송이면 제약 없음 (NULL이면 통과). 비주문 출고이면 유형이 보상품일 때 NOT NULL, 다른 유형이면 NULL',
        '`ORDER_ID`: 원인이 비주문 출고이면 NULL, 다른 원인이면 NOT NULL (DC-40 A)',
        '`NON_ORDER_TYPE_CD`, `NON_ORDER_REASON_CN`: 원인이 비주문 출고이면 NOT NULL, 다른 원인이면 NULL (DC-45 A). `MEMBER_ID`: 원인이 비주문 출고가 아니면 NULL (비주문이면 NULL이어도 통과) (DC-42 A)',
        '`NON_ORDER_RECIPIENT_JSON_ENC`: 원인이 비주문 출고가 아니거나 상태가 일부 출고·출고 완료·취소이면 NULL (DC-234 A)',
        '`SOURCE_WAYBILL_ACCIDENT_ID`: 원인이 사고 재발송이면 NOT NULL, 다른 원인이면 NULL',
        '`SOURCE_SHIPMENT_WAYBILL_ID`: 원인이 반송 재발송·출고 누락 재발송이면 NOT NULL, 다른 원인이면 NULL (DC-33 A, DC-37 A)',
        '`PRECEDING_PICKUP_REQUEST_ID`: 원인이 교환 재발송이 아니면 NULL (교환 재발송이면 NULL이어도 통과 = 맞교환). 상태가 회수 도착 대기이면 NOT NULL (DC-34 A). 선행 회수 요청이 회수 완료가 되면 대기를 푼다 (DC-58 A)',
        '`LEGAL_SHIP_DUE_BASE_DT`, `LEGAL_SHIP_DUE_DT`: 원인이 주문이면 둘 다 NOT NULL, 원인이 비주문 출고이면 둘 다 NULL. 둘 다 있으면 기한 >= 기산일',
        '`GUARANTEED_ARRIVAL_DT`, `GUARANTEE_SHIP_CUTOFF_AT`: 서비스 유형이 도착 보장이면 둘 다 NOT NULL, 일반이면 둘 다 NULL (DC-4 A, DC-55 A)',
        '`INTERNAL_SHIP_TARGET_DT`: 원인이 주문이면 NULL, 다른 원인이면 NOT NULL (DC-54 A)',
        '`INITIAL_PROMISED_SUPPLY_DT`, `PROMISED_SUPPLY_BASIS_CD`: `CURRENT_PROMISED_SUPPLY_DT`가 NOT NULL이면 둘 다 NOT NULL, NULL이면 둘 다 NULL (DC-56 A, DC-57 A)',
        '`HOLD_RELEASED_AT`이 NOT NULL이면 `HELD_AT` NOT NULL이고 해제 >= 보류. `HELD_AT`이 NULL이면 `SHIPMENT_HOLD_REASON_CD`도 NULL',
        '보류 중 ⇔ 남은 보류: `(HELD_AT IS NOT NULL AND HOLD_RELEASED_AT IS NULL)` ⇔ `ACTIVE_HOLD_CNT > 0` (양방향, DC-149 A). `HOLD_RELEASED_AT`이 NOT NULL이면 `ACTIVE_HOLD_CNT` = 0 (DC-142 A)',
        '상태가 취소이면 `CANCELED_AT`, 취소 사유 NOT NULL. 다른 상태이면 둘 다 NULL',
        '`REQUEST_COMPLETED_AT`: 상태가 출고 완료이면 NOT NULL이고 >= `REQUESTED_AT`, 다른 상태이면 NULL (DC-49 A)',
        '`WAREHOUSE_RELEASED_AT`: 상태가 창고 작업 중·일부 출고·출고 완료이면 NOT NULL (다른 상태는 NULL이어도 통과) (DC-49 A)',
        '상태가 출고 가능일 대기이면 `CURRENT_PROMISED_SUPPLY_DT` NOT NULL (DC-51 A)',
        '예외 수동 처리: 사유와 표시 일시는 둘 다 NULL이거나 둘 다 NOT NULL. 완료 일시가 NOT NULL이면 표시 일시 NOT NULL이고 완료 >= 표시'])

# =========================================================== 2. 출고 요청 상품
table(t='DLV_SHIPMENT_REQUEST_ITEM', ko='출고 요청 상품 (요청 안의 대상과 수량)', en='Shipment Request Item',
 desc='출고 요청 1건 안의 대상 1개. 주문 상품, 주문 사은품, 클레임 상품(교환·수선 재발송) 중 하나를 가리키고, 실물은 SKU나 비판매 품목 중 하나다 (DC-5 A). 주문 1-5 A의 "주문 상품 단위"는 이 행으로 지켜진다. 2차에는 창고 피킹 줄 `SCM_PICKING_LINE`이 이 행을 FK로 가리킨다. 배송 쪽 컬럼은 없고, 피킹 줄 지시 수량 합계 ≤ 남은 출고 수량은 앱 검사 + 매일 검증, 배송 상태는 창고 작업 중 그대로다 (DC-223 A, 창고 WC-160 A).',
 basis='1-1 B, DC-5 A, DC-15 A, DC-23 A, 주문 1-5 A, 주문 4-4 A, 상품 M-12 C, DC-46 A~DC-48 B, DC-64 A, DC-67 A, DC-71 A, DC-106 A~DC-114 재확인 A, 주문 OC-139 A, DC-175 A, DC-176 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 출고 요청과 함께 지운다',
 cols=[
 ('식별', [
  ('SHIPMENT_REQUEST_ITEM_ID','출고 요청 상품 ID','Shipment Request Item Unique Identifier',ID,'N','','PK',''),
  fk('SHIPMENT_REQUEST_ID','출고 요청 ID','Shipment Request Identifier','DLV_SHIPMENT_REQUEST'),
  cd('SHIPMENT_REQUEST_REASON_CD','출고 요청 원인 코드','Shipment Request Reason Code (Copied from Parent)',n=30,ck='CK (값 목록), 복합 FK',
     desc='원인별 대상 조합을 이 행의 CK로 막으려고 복사한다 (DC-5 A 후속 A, 2026-11-27). 복합 FK (`SHIPMENT_REQUEST_ID`, `SHIPMENT_REQUEST_REASON_CD`) → 부모 UK (`SHIPMENT_REQUEST_ID`, `SHIPMENT_REQUEST_REASON_CD`)로 부모 값과 다를 수 없다. 원인은 바꾸지 않는다.'),
 ]),
 ('대상', [
  ref('ORDER_ITEM_ID','대상 주문 상품 ID','Target Order Item Identifier',
      desc='원인이 주문인 판매 상품. 실물은 SKU다 (CK, DC-67 A). 그 주문 상품이 부모 요청의 주문에 속하는지, `SKU_ID`가 주문 상품의 SKU와 같은지는 애플리케이션이 요청을 만들 때 검사한다 (FK 없는 값 참조).'),
  ref('FREEBIE_ORDER_ID','대상 사은품 주문 ID','Target Free Gift Order Identifier',
      desc='원인이 주문(또는 출고 누락 재발송)인 사은품. 값은 주문 부가 정보 `ORD_ORDER_SUPPLEMENT`의 PK(`ORDER_ID`)이고, 주문당 사은품 1종이라 한 행을 가리킨다 (주문 OC-139 A). '
           '부모 요청의 `ORDER_ID`와 같은지, 실물 `FREEBIE_ITEM_ID`·요청 수량이 부가 정보의 `FREEBIE_ITEM_ID`·`FREEBIE_QTY`와 맞는지는 애플리케이션이 검사한다 (DC-71 A). 실물은 비판매 품목.'),
  ref('CLAIM_ITEM_ID','대상 클레임 상품 ID','Target Claim Item Identifier',
      desc='교환·수선 재발송. 원래 주문 상품은 클레임이 가리킨다. 회수 대상 클레임 상품(반품 때 돌려받는 사은품 포함, DC-46 A)은 회수 요청 상품 `DLV_PICKUP_REQUEST_ITEM`이 가리킨다 (DC-84 재확인 B). 클레임 상품 `CLM_CLAIM_ITEM`(이름 후보) 값 참조, FK 없음 (클레임 CL-39 A, DC-194 A).'),
  ('TARGET_TYPE_CD','출고 대상 유형 코드','Target Type Code (Generated)','VARCHAR(20)','Y','','생성 컬럼 (VIRTUAL)',
   "`GENERATED ALWAYS AS (CASE WHEN ORDER_ITEM_ID IS NOT NULL THEN 'ORDER_ITEM' WHEN FREEBIE_ORDER_ID IS NOT NULL THEN 'ORDER_FREEBIE' "
   "WHEN CLAIM_ITEM_ID IS NOT NULL THEN 'CLAIM_ITEM' ELSE 'NONE' END) VIRTUAL`. 원인별 대상 CK를 원인 × 대상 구분으로 쓰고, 창고 화면 필터에 쓴다 (DC-48 B). 이름은 MySQL 용어로 바꿈 (DC-131 A, 전에는 가상 컬럼)."),
  ('ORIGINAL_SHIPMENT_WAYBILL_ID','원본 출고 운송장 ID','Original Waybill Identifier',ID,'Y','','FK → `DLV_SHIPMENT_WAYBILL_ITEM` (복합 1)',
   '사고·반송·출고 누락 재발송이면 NOT NULL, 다른 원인이면 NULL (CK). 원래 요청 상품과 함께 복합 FK로 운송장 상품 PK를 가리켜, 그 상품이 그 박스에 실제로 담겨 있었음을 DB가 보장한다 (DC-47 B). '
   '부모 요청의 `SOURCE_SHIPMENT_WAYBILL_ID`(반송·출고 누락)나 사고의 운송장과 같은 값인지는 애플리케이션이 검사한다.'),
  ('ORIGINAL_SHIPMENT_REQUEST_ITEM_ID','원본 출고 요청 상품 ID','Original Shipment Request Item Identifier',ID,'Y','','복합 FK 2 → `DLV_SHIPMENT_WAYBILL_ITEM`',
   '재발송하는 원래 상품 행. 원래 행과 같은 대상인지, 재발송 수량 합계는 원래 운송장 상품의 재발송 수량 캐시 2개(`SHORTAGE_RESHIPMENT_REQUEST_QTY`, `WHOLE_BOX_RESHIPMENT_REQUEST_QTY`)와 그 CK가 막는다 (DC-47 B, DC-103 C·재확인 B). 창고 오류율을 상품 행 단위로 센다.'),
  cd('RESHIPMENT_BASIS_CD','재발송 근거 코드','Reshipment Basis Code','Y',n=30,
     desc='이 재발송이 원래 박스의 무엇을 메우는지 등록할 때 고정한다: 미수령 보충 / 훼손 대체 / 박스 전체. 원래 운송장 상품의 미수령 보충 재발송 수량 / 훼손 대체 재발송 수량 / 박스 전체 재발송 수량 캐시 중 하나를 늘리고(DC-123 A), 이 줄의 결품·취소·취소 대기만큼 같은 캐시를 줄인다(DC-124 A). '
          '등록 뒤 원래 운송장 상태가 바뀌어도 캐시를 정확히 되돌린다. 주문 상품 배송 완료 집계에서는 훼손 대체 줄만 뺀다 (DC-106 A). '
          'CK: 출고 누락 재발송 = 미수령 보충, 반송 재발송 = 박스 전체, 사고 재발송 = 셋 중 하나(NOT NULL), 다른 원인 = NULL.'),
 ]),
 ('실물', [
  fk('SKU_ID','실물 SKU ID','Physical SKU Identifier','PRD_SKU','Y','','판매 상품. 실물 둘 중 정확히 하나 (CK). 상품 마스터라 FK를 건다.'),
  fk('FREEBIE_ITEM_ID','실물 사은품 ID','Physical Free Gift Item Identifier','SCM_FREEBIE_ITEM','Y','',
     '사은품 등 (상품 M-12 C). 창고의 사은품 품목 마스터(2차, WC-101~WC-128)를 가리킨다. 컬럼은 1차이고 부모가 2차라 FK 제약은 2차에 건다 (1차-6 A, DC-202 A, DC-204 A). '
     '포장 확인에서 바코드가 있는 사은품은 스캔, 없는 품목은 작업자 수량 확인으로 확인한다 (DC-205 A, 2차).'),
  yn('BUNDLE_DELIVERY_YN','요청 당시 묶음 배송 가능 여부','Bundle Delivery Allowed Flag (Copied at Request)','Y',
     '출고 요청을 만들 때 실물 SKU의 상품 판매 상세 `PRD_STYLE_SALE_DETAIL.BUNDLE_DELIVERY_YN`을 복사하고 바꾸지 않는다(단독 배송 `SEPARATE`이면 상품 CHECK로 N). 사은품·비주문 실물 줄은 `Y`. '
     'N이면 이 줄을 담은 운송장에는 이 줄 하나만 담는다(같은 줄 수량 여러 개는 허용, 출고 합포장은 허용). 포장 판단과 매일 검증은 상품 현재 값이 아니라 이 사본을 본다 (상품 PC-298 A, DC-175 A, DC-176 A). '
     '예: 유리병 향수(N) 1개와 니트 1벌을 한 주문으로 사면 같은 출고에 운송장 2개.'),
 ]),
 ('수량', [
  qty('REQUEST_QTY','요청 수량','Requested Quantity',d='',ck='CK (>= 1)'),
  qty('PACKED_TOTAL_QTY','포장 수량 합계 (캐시)','Packed Total Quantity',
      '송장이 취소되지 않은 운송장(출발 대기 포함)의 운송장 상품 `PACKED_QTY` 합계의 캐시. 운송장 상품 저장, 송장 취소, 출고 되돌림 트랜잭션에서 고친다. '
      'CK 포장 수량 합계 + 결품 + 취소 + 취소 대기 <= 요청으로, 마지막 1벌을 두 박스에 담는 것을 박스를 저장할 때 막는다 (DC-111 A).'),
  qty('SHIPPED_QTY','출고 수량 (캐시)','Shipped Quantity',
      '출발한 출고(상태가 출발 대기가 아닌 출고)의 운송장 상품 `PACKED_QTY` 합계의 캐시. 출발 대기 출고의 수량은 창고 출발 트랜잭션에서 더한다 (DC-64 A). 송장이 취소된 운송장의 수량은 뺀다.'),
  qty('OUT_OF_STOCK_QTY','결품 수량','Out-of-Stock Quantity','공급 곤란 통지 대상 (전자상거래법 15조 2항).'),
  qty('CANCEL_PENDING_QTY','창고 확인 대기 취소 수량','Cancellation Pending Warehouse Confirmation Quantity',
      '창고 작업 중에 받은 줄 취소 중 WMS 작업 취소(선반 되돌림) 확인을 기다리는 수량. 확인되면 취소 수량으로 옮기고, 실패(이미 출발 등)하면 0으로 되돌린다. 이 수량은 박스에 담지 못한다 (DC-109 A, 재고 4-7 A). 2차에는 창고 피킹 줄 취소(아직 안 꺼냄)와 선반 되돌리기 작업 완료 트랜잭션이 같은 트랜잭션에서 옮기고, 이미 담았거나 출발했으면 0으로 되돌린다 (DC-224 A, 창고 WC-163 A).'),
  qty('CANCELED_QTY','취소 수량','Canceled Quantity','출고 전 취소된 수량.'),
  ('REMAINING_SHIP_QTY','남은 출고 수량','Remaining Quantity to Ship (Generated)','INT','Y','','생성 컬럼 (VIRTUAL)',
   '`GENERATED ALWAYS AS (REQUEST_QTY - SHIPPED_QTY - OUT_OF_STOCK_QTY - CANCELED_QTY - CANCEL_PENDING_QTY) VIRTUAL`. 창고가 지금 작업할 수 있는 수량이고 창고 화면 필터에 쓴다. 출고 완료 판정에는 쓰지 않는다: 창고 확인 대기 취소가 남은 줄이 있으면 완료가 아니고, 출고 완료는 모든 줄의 출고 + 결품 + 취소 = 요청이고 출고 합계 >= 1일 때다 (DC-150 A, DC-50 A). '
   '줄 처리 상태는 화면이 수량으로 계산한다 (DC-113 B).'),
 ]),
 ('결품', [
  qty('OUT_OF_STOCK_EVENT_CNT','결품 처리 횟수','Out-of-Stock Event Count',
      '이 줄에서 결품을 확정한 횟수. 결품마다 결품 처리 키가 다르다: 피킹 결품 `DLV_PICK:출고 요청 상품 ID:WMS 결품 통지 번호`, 실사 부족·입고 무산·검수 양품 부족은 재고가 쓰는 키(`WMS_COUNT:`, `PLAN_CANCEL:`, `INSPECT_SHORT:{입고 예정 ID}:`, DC-169 A). '
      '같은 통지 재시도는 같은 키라 재고 해제 UK 위반으로 함께 롤백된다. 결제 환불 요청은 결품 처리 키마다 하나 (DC-107 A·재확인 A, 재고 IC-175 A·IC-187 A).'),
  ('LAST_OUT_OF_STOCK_CONFIRMED_AT','마지막 결품 확정 일시','Last Out-of-Stock Confirmed At',TS,'Y','','',
   '이 줄에서 마지막으로 결품을 확정한 시각. 공급 곤란을 지체 없이 알렸는지 요청의 `SUPPLY_DIFFICULTY_NOTIFIED_AT`과 비교한다(전자상거래법 15조 2항). 결품 수량이 0이면 NULL, 1 이상이면 NOT NULL (CK) (DC-108 A).'),
  cd('LAST_OUT_OF_STOCK_REASON_CD','마지막 결품 사유 코드','Last Out-of-Stock Reason Code','Y',n=30,
     desc='피킹 결품 / 실사 부족 / 입고 무산 / 검수 양품 부족(DC-169 A). 고객 안내 사유. 결품할 때마다 덮어쓰고 이전 값은 결품 처리 키별 재고 해제 이력에 남는다. 일시와 함께 NULL / NOT NULL (CK) (DC-108 A).'),
 ]),
 ('취소', [
  ('CANCEL_PENDING_STARTED_AT','취소 대기 시작 일시','Cancellation Pending Since',TS,'Y','','',
   '취소 대기 수량이 0에서 1 이상이 된 시각. 대기가 0이면 NULL, 1 이상이면 NOT NULL (CK). WMS 응답이 늦은 줄을 예외 수동 처리로 올리는 기준 (DC-109 A).'),
  ('LAST_CANCELED_AT','마지막 상품 취소 확정 일시','Last Item Cancellation Confirmed At',TS,'Y','','',
   '이 줄의 취소 수량이 마지막으로 늘어난 시각. 취소 수량이 0이면 NULL, 1 이상이면 NOT NULL (CK). 요청 전체 취소 일시는 부모의 `CANCELED_AT` (DC-110 B).'),
  cd('LAST_CANCEL_REASON_CD','마지막 상품 취소 사유 코드','Last Item Cancellation Reason Code','Y',n=30,ck='CK (값 목록, 결품 제외)',
     desc='부모 출고 요청 취소 사유 `SHIPMENT_REQUEST_CANCEL_REASON_CD`의 값 목록을 재사용한다(값 목록 CK를 함께 고친다). 결품은 줄에서는 결품 수량으로 남으므로 CK로 막는다. 일시와 함께 NULL / NOT NULL (CK) (DC-110 B).'),
 ]),
 ('동시 갱신', [rowver('행 버전')]),
 ],
 idx=['FK `FK_DLV_SHIPMENT_REQUEST_ITEM_REQUEST_REASON` (`SHIPMENT_REQUEST_ID`, `SHIPMENT_REQUEST_REASON_CD`) → `DLV_SHIPMENT_REQUEST` UK (부모 값과 같게 보장, DC-5 A 후속 A)',
      'FK `FK_DLV_SHIPMENT_REQUEST_ITEM_ORIGINAL` (`ORIGINAL_SHIPMENT_WAYBILL_ID`, `ORIGINAL_SHIPMENT_REQUEST_ITEM_ID`) → `DLV_SHIPMENT_WAYBILL_ITEM` PK (DC-47 B)',
      'UK 함수 인덱스 3개 (같은 요청 안 같은 대상·같은 원래 줄 중복 방지, DC-114 A·재확인 A): (`SHIPMENT_REQUEST_ID`, `ORDER_ITEM_ID`, `(COALESCE(ORIGINAL_SHIPMENT_REQUEST_ITEM_ID, 0))`), '
      '(`SHIPMENT_REQUEST_ID`, `FREEBIE_ORDER_ID`, `(COALESCE(ORIGINAL_SHIPMENT_REQUEST_ITEM_ID, 0))`), (`SHIPMENT_REQUEST_ID`, `CLAIM_ITEM_ID`, `(COALESCE(ORIGINAL_SHIPMENT_REQUEST_ITEM_ID, 0))`). '
      '대상이 NULL인 행은 걸리지 않는다. 원래 줄이 없으면 0이라 같은 대상 두 줄을 막고, 재발송은 원래 줄마다 한 줄을 허용한다(합포장 박스 전체 재발송)',
      'IX `SHIPMENT_REQUEST_ID` (FK), `SKU_ID` (FK), `ORDER_ITEM_ID`, `FREEBIE_ORDER_ID`, `CLAIM_ITEM_ID` (값 참조), (`ORIGINAL_SHIPMENT_WAYBILL_ID`, `ORIGINAL_SHIPMENT_REQUEST_ITEM_ID`) (FK)',
      'IX `IX_DLV_SHIPMENT_REQUEST_ITEM_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`) (FK, 부모 2차라 FK 제약은 2차, DC-204 A)'],
 check=['대상 3개(`ORDER_ITEM_ID`, `FREEBIE_ORDER_ID`, `CLAIM_ITEM_ID`): 원인이 비주문 출고이면 셋 다 NULL, 다른 원인이면 정확히 하나만 NOT NULL (선행 6, DC-40 A)',
        '실물 2개(`SKU_ID`, `FREEBIE_ITEM_ID`) 중 정확히 하나만 NOT NULL. `FREEBIE_ORDER_ID`가 NOT NULL이면 `FREEBIE_ITEM_ID` NOT NULL, `ORDER_ITEM_ID`가 NOT NULL이면 `SKU_ID` NOT NULL (DC-67 A)',
        '`PACKED_TOTAL_QTY + OUT_OF_STOCK_QTY + CANCELED_QTY + CANCEL_PENDING_QTY <= REQUEST_QTY`, `SHIPPED_QTY <= PACKED_TOTAL_QTY` (DC-111 A, DC-109 A. 출고 수량은 포장 수량 합계에 들어 있어 따로 더하지 않는다)',
        '`RESHIPMENT_BASIS_CD`: 원인이 출고 누락 재발송이면 `SHORTAGE`, 반송 재발송이면 `WHOLE_BOX`, 사고 재발송이면 NOT NULL(값 셋 중 하나), 다른 원인이면 NULL (DC-106 A)',
        '`OUT_OF_STOCK_QTY = 0`이면 `OUT_OF_STOCK_EVENT_CNT = 0`이고 `LAST_OUT_OF_STOCK_CONFIRMED_AT`, `LAST_OUT_OF_STOCK_REASON_CD`가 NULL. 1 이상이면 횟수 >= 1이고 두 컬럼 NOT NULL (DC-107 A, DC-108 A)',
        '`CANCEL_PENDING_QTY = 0`이면 `CANCEL_PENDING_STARTED_AT` NULL, 1 이상이면 NOT NULL (DC-109 A)',
        '`CANCELED_QTY = 0`이면 `LAST_CANCELED_AT`, `LAST_CANCEL_REASON_CD`가 NULL, 1 이상이면 둘 다 NOT NULL. `LAST_CANCEL_REASON_CD <> OUT_OF_STOCK` (NULL이면 통과) (DC-110 B)',
        '원인 × 대상 구분 `TARGET_TYPE_CD` (DC-5 A 후속 A, DC-48 B): 주문·출고 누락 재발송 = `ORDER_ITEM`·`ORDER_FREEBIE` / 사은품 후속 발송 = `ORDER_FREEBIE` (DC-227 A) / 교환·수선 재발송 = `CLAIM_ITEM` / 비주문 출고 = `NONE` / 사고·반송 재발송 = `NONE`이 아님 (원래 행과 같은 구분인지는 애플리케이션이 `ORIGINAL_SHIPMENT_REQUEST_ITEM_ID`로 검사)',
        '`ORIGINAL_SHIPMENT_WAYBILL_ID`, `ORIGINAL_SHIPMENT_REQUEST_ITEM_ID`: 둘 다 NULL이거나 둘 다 NOT NULL. 원인이 사고·반송·출고 누락 재발송이면 NOT NULL, 다른 원인이면 NULL (DC-47 B)'])

# =========================================================== 3. 출고
table(t='DLV_SHIPMENT', ko='출고 (실제로 나간 단위, 공급 기록)', en='Shipment',
 desc='창고에서 실제로 나간 단위 1건. 송장을 발급할 때 "출발 대기"로 만들고, 박스가 창고를 떠날 때 출고가 된다 (DC-64 A). 보낸 곳(받는 사람, 주소)과 일시를 한 번만 둔다 (1-1 B). 요청 1건이 출고 N건으로 나뉘거나(분할), '
      '수령인·주소·서비스 유형이 같은 요청 N건이 출고 1건으로 합쳐질 수 있다(합포장, DC-24 B). 요청과의 관계는 운송장 상품 → 요청 상품으로 이어지므로 요청 ID를 직접 두지 않는다. '
      '회수는 회수 접수 `DLV_PICKUP`에 따로 둔다 (DC-84 재확인 B). 출발 전 취소·출고 확정 무효도 행을 지우지 않고 상태로 닫는다 (DC-115 A, DC-119 A).',
 basis='1-1 B, 2-1 B(DC-84로 변경), DC-1 B, DC-6 A, DC-7 A, DC-24 B, DC-27 B, DC-28 A, DC-41 A, DC-64 A, DC-66 A, DC-68 A, DC-84 재확인 B, DC-91 A, DC-115 A~DC-122 A, 주문 OC-107 A, 주문 OC-224 C, 전자상거래법 시행령 6조',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, pii=True,
 keep=('개인정보: 주문(재발송이면 원래 주문)의 보유 사유·기산일·파기 예정일을 복사해 주문과 같은 날 NULL로 바꾼다. 주문 파기 예정일이 바뀌면 같은 트랜잭션에서 고친다. '
       '합포장 출고는 묶인 주문 중 가장 늦은 날을 복사한다. 배송 요청 사항은 주문 규칙(5-8 B)처럼 먼저 지운다 (DC-27 B). 비주문 출고는 배송 완료(반송이면 반송 완료) 일자 + 1년을 파기 예정일로 둔다. 주문 출고와 합포장되면 가장 늦은 날 (DC-40 A, DC-41 A). 행: 파기 예정일이 지난 뒤 개인정보를 지우고 같은 배치에서 행을 지운다 (DC-28 A). '
       '비주문 출고만 든 출고는 1년 뒤 개인정보만 지우고, 행은 재고 원장과 같은 때(출고 일자가 속한 사업연도의 법인세 신고기한 + 5년, 정책값 `STOCK_POLICY.CORPORATE_TAX_FILING_DUE`)까지 둔다. 두 일 모두 배치 `DLV_NON_ORDER_PURGE`가 한다 (DC-229 A, 재고 IC-291 A)'),
 cols=[
 ('식별', [
  ('SHIPMENT_ID','출고 ID','Shipment Unique Identifier',ID,'N','','PK',''),
  ('SHIPMENT_NO','출고 번호','Shipment Number (Warehouse Business Key)','VARCHAR(15)','N','','UK, CK (형식)',
   '창고 작업 지시서와 출고 확인에 쓰는 유일한 배송 업무 번호 (DC-1 B). 재사용 금지. 출고 생성일 8자리 + 하이픈 + 무작위 6자리 (예: `20261205-K3F8QZ`), 하이픈 포함 15자. '
   '무작위 부분은 영문 대문자·숫자에서 헷갈리는 글자(0, O, 1, I, L)를 뺀 31개 문자. CK 형식: `^[0-9]{8}-[2-9A-HJKMNP-Z]{6}$`. 앞 8자리는 한국 시간 기준 `CREATED_AT`의 일자다. '
   'UK 충돌 때 애플리케이션이 다시 만든다. 주문번호와 같은 규칙이다 (DC-172 A, 주문 OC-59 A·OC-67 A).'),
 ]),
 ('상태·일시', [
  cd('SHIPMENT_STATUS_CD','출고 상태 코드','Shipment Status Code (Waybill Status Summary)',n=30,
     desc='운송장 결과 수 캐시로부터 정한다(DC-117 A): 유효 운송장이 모두 배송 완료면 배송 완료, 모두 반송 완료면 반송 완료, 모두 분실이면 분실, 모두 최종 결과인데 섞이면 혼합 종결 (DC-116 A). '
          '다만 출발 대기 → 출고는 운송장이 아니라 창고 출발 확인이, 출발 전 취소·출고 확정 무효는 그 처리 트랜잭션이 바꾼다 (DC-64 A, DC-115 A, DC-119 A). 바뀔 때마다 상태 이력에 남긴다 (T-1 C). 회수 값은 회수 접수 상태 `PICKUP_STATUS_CD`로 옮겼다 (DC-91 A).'),
  ('STATUS_CHANGED_AT','출고 상태 변경 일시','Shipment Status Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '행을 만들 때와 상태가 바뀔 때마다 고친다. 출발 대기·일부 배송 완료 정체 목록과 예외 대상(출발 대기 정체)을 찾는 배치가 쓴다 (DC-121 A).'),
  ('SHIPPED_AT','창고 출발 일시','Shipped At (Left Warehouse)',TS,'Y','','',
   '상태가 출발 대기·출발 전 취소이면 NULL, 다른 상태이면 NOT NULL (CK, DC-64 A, DC-115 A). 출고 확정 무효이면 잘못 기록된 값을 그대로 남긴다 (DC-119 A). 박스가 실제로 창고를 떠난 출발 트랜잭션에서 채우고, '
   '같은 트랜잭션에서 요청 상품 출고 수량, 재고 확보 출고·현재고·원장 (재고 1-5 A), 주문 상품 `SHIPPED_AT` (주문 1-7 A)을 반영한다. 송장 발급 시각은 운송장 `WAYBILL_ISSUED_AT`이다.'),
  ('DELIVERED_AT','전체 배송 완료 일시','Delivered At (Last Waybill)',TS,'Y','','',
   '출고의 모든 유효 운송장이 완료된 때. 출고 단위의 완료이고, 주문 상품의 배송 완료는 이 값이 아니라 주문 상품별 배송 완료 수량으로 정한다 (DC-68 A, 세부 4-8 변경). 반송·분실이 섞여 종결되면 NULL이다 (DC-116 A).'),
  ('CLOSED_AT','출고 종결 일시','Shipment Closed At',TS,'Y','','',
   '유효 운송장이 모두 최종 결과(배송 완료·반송 완료·분실)가 된 때, 또는 출발 전 취소·출고 확정 무효가 확정된 때. 종결 상태(배송 완료, 반송 완료, 분실, 혼합 종결, 출발 전 취소, 출고 확정 무효)이면 NOT NULL, 다른 상태이면 NULL (CK). '
   '사고 조사로 분실이 배송 완료로 정정되면 상태만 다시 계산하고 종결은 유지한다 (DC-116 A).'),
 ]),
 ('운송장 결과 수', [
  ('VALID_WAYBILL_CNT','유효 운송장 수 (캐시)','Valid Waybill Count','INT','N','0','CK (>= 0)',
   '송장이 취소되지 않은 운송장 수의 캐시. 운송장을 만들거나 송장을 취소하는 트랜잭션이 `수 = 수 ± 1`로 고친다. 출발 때 박스 수 대조에도 쓴다 (DC-117 A).'),
  ('DELIVERED_WAYBILL_CNT','배송 완료 운송장 수 (캐시)','Delivered Waybill Count','INT','N','0','CK (>= 0)',
   '유효 운송장 중 배송 완료 수의 캐시. 운송장 상태를 바꾸는 트랜잭션이 출고 행을 같은 트랜잭션에서 고쳐, 동시 이벤트도 행 잠금 순서로 맞는다 (DC-117 A).'),
  ('COURIER_RETURNED_WAYBILL_CNT','반송 완료 운송장 수 (캐시)','Returned Waybill Count','INT','N','0','CK (>= 0)','유효 운송장 중 반송 완료 수의 캐시 (DC-117 A).'),
  ('LOST_WAYBILL_CNT','분실 운송장 수 (캐시)','Lost Waybill Count','INT','N','0','CK (>= 0)',
   '유효 운송장 중 분실 수의 캐시. 사고 조사로 분실이 배송 완료로 정정되면 이 수 −1, 배송 완료 수 +1 (DC-117 A).'),
 ]),
 ('출발 전 취소', [
  ('CANCEL_REQUESTED_AT','출발 전 취소 요청 일시','Pre-Dispatch Cancellation Requested At',TS,'Y','','',
   '출발 대기 출고의 취소를 요청한 시각. NOT NULL이면 출발 확정을 막는다(출고 이후 상태이면 NULL, CK). 창고가 박스를 풀고 송장을 취소하면 취소를 확정하고, 이미 떠나 실패하면 비운다 (DC-115 A).'),
  ('CANCELED_AT','출발 전 취소 확정 일시','Pre-Dispatch Cancellation Confirmed At',TS,'Y','','',
   '유효 운송장이 모두 송장 취소된 뒤(애플리케이션 검사) 출고를 닫은 시각. 상태가 출발 전 취소이면 NOT NULL, 다른 상태이면 NULL (CK, DC-115 A).'),
  cd('SHIPMENT_CANCEL_REASON_CD','출발 전 취소 사유 코드','Pre-Dispatch Cancellation Reason Code','Y',n=30,
     desc='주문 취소 / 배송지 변경(합포장 출고에서 일부 주문만 바뀜, DC-122 A) / 출고 재구성 / 기타. 취소 요청 때 채우고, 요청 일시와 함께 NULL / NOT NULL (CK, DC-115 A).'),
 ]),
 ('출고 확정 무효', [
  ('DISPATCH_VOIDED_AT','출고 확정 무효 일시','Dispatch Voided At',TS,'Y','','',
   '출발로 확정했으나 박스가 하나도 나가지 않았고 그 박스로 보내지 않을 때 무효로 한 시각. 한 트랜잭션에서 운송장 송장 취소, 재고 출고 되돌림(`LEDGER_REV:`), 요청 상품 출고 수량·포장 수량 합계 −n, 주문 상품 출고 일시 정정, 종결 일시를 함께 처리한다. '
   '택배사 집화 이벤트가 있으면 무효로 할 수 없다(애플리케이션 검사). 일부 박스만 남았으면 그 운송장만 같은 방식으로 되돌리고 출고 상태는 유지한다. 다음 집화에 그대로 떠나면 무효가 아니라 `SHIPPED_AT` 정정이다 (DC-119 A, 재고 IC-286 A).'),
  cd('DISPATCH_VOID_REASON_CD','출고 확정 무효 사유 코드','Dispatch Void Reason Code','Y',n=30,
     desc='상차 누락 / 잘못 확정 / 기타. 상태가 출고 확정 무효이면 무효 일시와 함께 NOT NULL, 다른 상태이면 둘 다 NULL (CK, DC-119 A).'),
 ]),
 ('고객 쪽 주소', [
  ('RECIPIENT_NM','수령인 이름','Recipient Name','VARCHAR(50)','Y','','',
   '평문 + 저장 암호화 (회원 C-72). 주문(또는 클레임)에서 출고할 때 복사한 실제 보낸 곳이다 (DC-6 A). 필수 여부는 애플리케이션이 검증한다 (파기 대상, 선행 7).'),
  ('RECIPIENT_MOBILE_PHONE_NUMBER_ENC','수령인 휴대폰 번호 암호문','Recipient Mobile Phone Number Ciphertext','VARBINARY(49)','Y','','',
   'AES-256-GCM (선행 5). 검색용 해시는 주문에 있어 두지 않는다 (DC-6 A).'),
  ('POSTAL_CODE_VAL','배송지 우편번호','Delivery Postal Code','VARCHAR(5)','Y','','CK (숫자 5자리)','NULL이면 통과 (파기 뒤).'),
  ('ROAD_ADDR','배송지 도로명 주소','Delivery Road Name Address','VARCHAR(100)','Y','','','평문 + 저장 암호화 (회원 C-72).'),
  ('LOT_NUMBER_ADDR','배송지 지번 주소','Delivery Lot Number Address','VARCHAR(100)','Y','','',''),
  ('DETAIL_ADDRESS_ENC','배송지 상세 주소 암호문','Delivery Detail Address Ciphertext','VARBINARY(229)','Y','','','평문 최대 200바이트.'),
  cd('DELIVERY_PLACE_CD','수령 장소 코드','Delivery Place Code','Y',desc='회원 코드 그룹을 함께 쓴다 (주문 5-6 A).'),
  ('DELIVERY_ADDRESS_VER','출고 배송지 버전','Shipment Delivery Address Version','INT','N','1','CK (>= 1)',
   '출발 전에 묶인 주문이 모두 같은 새 배송지로 바뀌면 수령인·연락처·주소를 덮어쓰고 1 올린다. 송장 배송지 버전(운송장 `LABEL_ADDRESS_VER`)이 이 값과 다른 유효 운송장이 있으면 출발을 막고 송장을 다시 받는다(DC-8 A 재발번) (DC-118 B). '
   '합포장 출고에서 일부 주문만 바뀌면 덮어쓰지 않고 출발 전 취소(사유 배송지 변경) 뒤 주문별로 새 출고를 만든다 (DC-122 A).'),
  ('DELIVERY_REQUEST_ENC','배송 요청 사항 암호문','Delivery Request Note Ciphertext','VARBINARY(329)','Y','','',
   '평문 최대 300바이트. 주문 규칙(5-8 B)과 같은 시점(주문 상품이 모두 구매 확정되고 회수가 없을 때)에 NULL로 바꾼다 (DC-27 B). '
   '공동현관 출입 방법은 두지 않고, 택배사에 보낼 때 주문 값을 읽어 넘긴다 (DC-7 A).'),
 ]),
 ('도서산간', [
  cd('REMOTE_AREA_CD','도서산간 구분 코드','Remote Area Type Code (Judged at Shipment)',
     desc='출고할 때 기준표로 다시 판단한 값. 주문 값과 다를 수 있다 (주문 OC-107 A). 주문 코드 그룹을 함께 쓴다.'),
  fk('REMOTE_AREA_POSTCODE_ID','도서산간 판정 기준 ID','Remote Area Postcode Basis Identifier','DLV_REMOTE_AREA_POSTCODE','Y','',
     '구분이 해당 없음이면 NULL, 제주·도서산간이면 NOT NULL (CK).'),
 ]),
 ('출고 창고', [
  fk('WAREHOUSE_ID','출고 창고 ID','Warehouse Identifier','SCM_WAREHOUSE','N','',
     '묶인 요청과 같다. 출고 센터만 쓴다 (DC-66 A).'),
 ]),
 ('예외 수동 처리', [
  cd('SHIPMENT_MANUAL_CHECK_REASON_CD','출고 예외 수동 처리 사유 코드','Shipment Exception Manual Handling Reason Code','Y',n=30,
     desc='출발을 막았거나 오래 멈춘 출고 (DC-120 A, DC-76 B). 재고 창고·SKU 불일치 / 묶인 요청 보류 / 송장 배송지 버전 불일치 / 포장 확인 누락 / 출발 대기 정체 / 취소 확인 지연 / 기타. 다시 대상이 되면 덮어쓰고 이전 처리는 관리자 작업 로그에 남는다.'),
  ('MANUAL_CHECK_FLAGGED_AT','예외 수동 처리 대상 표시 일시','Exception Manual Handling Flagged At',TS,'Y','','','사유 코드와 함께 채운다 (CK).'),
  ('MANUAL_CHECK_RESOLVED_AT','예외 수동 처리 완료 일시','Exception Manual Handling Resolved At',TS,'Y','','',
   'NULL이면 미처리 (표시 일시가 있을 때). 처리한 관리자와 내용은 관리자 작업 로그에 남긴다.'),
 ]),
 ('동시 갱신', [rowver('행 버전')]),
 ],
 idx=['IX `REMOTE_AREA_POSTCODE_ID`, `WAREHOUSE_ID` (FK, DC-66 A), (`SHIPMENT_STATUS_CD`, `SHIPPED_AT`)',
      'IX (`SHIPMENT_STATUS_CD`, `STATUS_CHANGED_AT`) (정체 목록, DC-121 A)',
      'IX `IX_DLV_SHIPMENT_MANUAL_CHECK_OPEN` (함수 인덱스, 출고 요청과 같은 식, DC-120 A)',
      'IX `PII_RETENTION_END_DT` (파기 배치, 선행 7)'],
 check=['상태가 출발 대기·출발 전 취소이면 `SHIPPED_AT` NULL, 다른 상태이면 `SHIPPED_AT` NOT NULL (DC-64 A, DC-115 A)',
        '상태가 배송 완료이면 `DELIVERED_AT` NOT NULL',
        '`CLOSED_AT`: 상태가 배송 완료·반송 완료·분실·혼합 종결·출발 전 취소·출고 확정 무효이면 NOT NULL, 다른 상태이면 NULL (DC-116 A)',
        '운송장 결과 수: `DELIVERED_WAYBILL_CNT + COURIER_RETURNED_WAYBILL_CNT + LOST_WAYBILL_CNT <= VALID_WAYBILL_CNT`. 상태가 배송 완료이면 배송 수 = 유효 수 > 0, 반송 완료이면 반송 수 = 유효 수 > 0, 분실이면 분실 수 = 유효 수 > 0, '
        '혼합 종결이면 세 수 합 = 유효 수 > 0이고 셋 중 어느 것도 유효 수와 같지 않음, 출고·배송 중·일부 배송 완료·반송 중이면 세 수 합 < 유효 수 (DC-117 A, DC-116 A)',
        '`CANCEL_REQUESTED_AT`, `SHIPMENT_CANCEL_REASON_CD`는 둘 다 NULL이거나 둘 다 NOT NULL. 상태가 출발 대기·출발 전 취소가 아니면 둘 다 NULL. 상태가 출발 전 취소이면 둘 다 NOT NULL이고 `CANCELED_AT` NOT NULL, 다른 상태이면 `CANCELED_AT` NULL (DC-115 A)',
        '`DISPATCH_VOIDED_AT`, `DISPATCH_VOID_REASON_CD`: 상태가 출고 확정 무효이면 둘 다 NOT NULL, 다른 상태이면 둘 다 NULL (DC-119 A)',
        '예외 수동 처리: 출고 요청과 같은 규칙 (DC-120 A)',
        '`REMOTE_AREA_CD = NONE`이면 `REMOTE_AREA_POSTCODE_ID` NULL, 다른 값이면 NOT NULL'])

# =========================================================== 4. 운송장
table(t='DLV_SHIPMENT_WAYBILL', ko='출고 운송장 (택배 박스 1개에 붙인 송장 1장)', en='Shipment Waybill',
 desc='출고 안의 택배 박스 1개에 붙인 운송장 1장. 회수 박스는 회수 운송장 `DLV_PICKUP_WAYBILL`이고, 이 테이블 물리명은 그대로 둔다 (DC-87 A). 운송장 번호(송장번호) 1개를 갖고, 택배사 추적 이벤트가 상태를 바꾼다 (T-1 C). 송장을 다시 받으면 새 행을 만든다 (DC-8 A). '
      '배송 완료의 근거와 핵심 일시를 복사해 두어, 추적 이벤트(1년)를 지운 뒤에도 공급 기록이 남는다 (DC-9 A, DC-14 B).',
 basis='1-1 B, 3-9 C, T-1 C, T-5 A, T-6 A, DC-8 A~DC-12 B, DC-14 B, DC-25 A, DC-61 A, DC-62 B, DC-68 A, DC-70 A, DC-77 B, DC-80 B, DC-83 A, DC-87 A, DC-88 A, 주문 OC-196 C, 선행 13, 택배 표준약관 12·14·15·20조, DC-178 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 출고와 함께 지운다. 사고 행이 있으면 사고를 먼저 지운다',
 cols=[
 ('식별', [
  ('SHIPMENT_WAYBILL_ID','출고 운송장 ID','Waybill Unique Identifier',ID,'N','','PK',''),
  fk('SHIPMENT_ID','출고 ID','Shipment Identifier','DLV_SHIPMENT'),
  ('LABEL_ADDRESS_VER','송장 발급 당시 배송지 버전','Label Delivery Address Version','INT','N','','CK (>= 1)',
   '송장을 발급할 때 출고 `DELIVERY_ADDRESS_VER`를 복사한다. 출발 때 유효 운송장이 모두 출고 버전과 같아야 한다. 다르면 출발을 막고(예외 사유 송장 배송지 버전 불일치) 재발번으로 새 버전 송장을 붙인다 (DC-118 B, DC-8 A).'),
  ('TRACKING_NO','운송장 번호','Waybill Tracking Number','VARCHAR(30)','N','','UK',
   '단독 UK (선행 13). 포장할 때 택배사 API로 받는다 (T-6 A). 회수 송장은 회수 운송장의 단독 UK이고, 두 테이블 사이 중복은 애플리케이션이 발번 때 송장번호 이름 잠금(`GET_LOCK`, 이름 `DLV_WAYBILL_NO:송장번호`)을 트랜잭션 시작 전에 잡고, 결과가 1일 때만 두 테이블을 잠금 읽기(`FOR SHARE`)로 조회해 막는다. 0·NULL이면 등록을 실패로 돌려 재시도 또는 연동 예외로 남긴다. 커밋·롤백 뒤 `RELEASE_LOCK`으로 푼다. 매일 검증 배치가 다시 본다 (DC-88 A, DC-153 A, DC-158 A). 택배사가 보존 기간(5년) 안에 번호를 다시 쓰지 않는다는 전제다 [확인 필요: 택배사 계약, 3-9 C].'),
  fk('EXTERNAL_VENDOR_ID','택배사 외부 업체 ID','Courier External Vendor Identifier',VENDOR,'N','',
     '외부 업체 마스터 (선행 13, 이름 후보). 택배사는 1곳이지만 행마다 남긴다.'),
  ('COURIER_CUSTOMER_CD','발번 당시 택배사 고객 코드','Carrier Customer Code Used for Issuance','VARCHAR(30)','N','','',
   '송장을 발번할 때 출고 창고 행 `SCM_WAREHOUSE.COURIER_CUSTOMER_CD`를 복사하고 이후 고치지 않는다(재발번은 새 행이 그때 값을 복사). 택배사 계약이 바뀌어도 운임 정산 대사 기준이 행에 남는다. 집화 영업소 코드는 복사하지 않고 창고 행에서 읽는다. 형식은 [확인 필요: 택배사 계약] (DC-190 A, WMS WC-5 A).'),
 ]),
 ('상태', [
  cd('SHIPMENT_WAYBILL_STATUS_CD','출고 운송장 상태 코드','Waybill Status Code',n=30,
     desc='추적 이벤트(택배사, 관리자 정정, 시스템)가 바꾼다. 상태 이력 테이블에는 남기지 않고 추적 이벤트가 이력이다 (T-1 C).'),
  ('STATUS_EVENT_OCCURRED_AT','상태 판정 근거 이벤트 발생 일시','Current Status Event Occurred At',TS,'Y','','',
   '늦게 온 이벤트의 발생 일시가 이 값보다 앞서면 이벤트만 쌓고 상태는 바꾸지 않는다 (DC-13 A). 추적 멈춤 감지에도 쓴다 (세부 4-10).'),
  fk('REISSUED_FROM_SHIPMENT_WAYBILL_ID','재발번 원본 출고 운송장 ID','Reissued From Waybill Identifier','DLV_SHIPMENT_WAYBILL','Y','UK',
     '송장을 다시 받으면 새 행이 이전 행을 가리키고, 이전 행은 "송장 취소" 상태가 된다. 운송장 상품도 새 행으로 옮긴다 (DC-8 A). 이전 행 하나에 새 행은 하나 (UK).'
      ' 자기 행을 가리키지 않는지는 애플리케이션이 재발번할 때 검사하고 매일 검증 배치가 확인한다. MySQL CHECK는 `AUTO_INCREMENT` 컬럼(자기 ID)을 쓸 수 없어 CHECK를 두지 않는다 (DC-130 A, 주문 OC-253 A·상품 PC-118 A와 같음).'),
 ]),
 ('배송 완료', [
  ('DELIVERED_AT','배송 완료 일시','Delivered At',TS,'Y','','',
   '청약철회 기간의 기산점이고 증명 책임은 판매자에게 있다 (전자상거래법 17조 5항). 회수의 반환받은 날은 회수 운송장 `DELIVERED_AT`이다 (DC-21 A). 상태가 배송 완료이면 NOT NULL (CK). '
   '이 값이 채워질 때 담긴 주문 상품마다 배송 완료 수량을 계산해, 다 받은 운송장의 이 값을 주문 상품 `DELIVERED_AT`에 쓴다 (DC-68 A).'),
  cd('DELIVERY_HANDOVER_METHOD_CD','인도 방법 코드','Receipt Method Code','Y',
     desc='택배사가 알려 준 인도 방법 (택배 표준약관 15조, DC-9 A). 수령자 이름은 저장하지 않는다.'),
  ('DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL','배송 완료 근거 택배사 원래 이벤트 코드','Delivery Evidence Courier Event Code','VARCHAR(30)','Y','','',
   '배송 완료로 판정한 이벤트의 택배사 원래 코드를 복사한다. 이벤트 FK는 두지 않는다 (이벤트 파티션 제거, DC-9 A).'),
  ('DELIVERY_EVIDENCE_LOCATION_NM','배송 완료 근거 위치명','Delivery Evidence Location Name','VARCHAR(34)','Y','','','근거 이벤트의 위치(영업소)를 복사한다 (DC-9 A).'),
  ('DELIVERY_EVIDENCE_PROOF_REF_VAL','배송 완료 인도 증빙 참조값','Delivery Evidence Proof Reference Value','VARCHAR(100)','Y','','',
   '근거 이벤트의 택배사 인도 증빙 참조값(예: 인도 확인서 번호)을 복사한다. 이벤트는 발생한 달의 말일부터 12개월이 지나면 지워지지만(DC-191 A) 운송장 행은 5년 남아 청약철회 기산점 증명에 쓴다 (DC-138 A, 전자상거래법 17조 5항). 수령 방법도 근거 이벤트의 값을 복사한다.'),
  ('MANUAL_DELIVERY_BASIS_CN','수기 배송 완료 확인 근거','Manual Delivery Confirmation Basis','VARCHAR(167)','Y','','',
   '관리자가 배송 완료를 직접 넣을 때 무엇을 보고 확인했는지 (예: 택배사 조회 화면 10:00 문 앞 배달). 택배사 이벤트로 완료되면 NULL. '
   '운송장 행은 5년 보존이라 청약철회 기산점 증명(전자상거래법 17조 5항)이 함께 남는다. 수기 입력 3개는 모두 NULL이거나 모두 NOT NULL (CK) (DC-70 A).'),
  ('MANUAL_DELIVERY_INPUT_AT','수기 배송 완료 입력 일시','Manual Delivery Input At',TS,'Y','','',
   '관리자가 배송 완료를 넣은 시각 (예: 14:00). 실제 배달 시각은 `DELIVERED_AT`(예: 10:00)이다. `UPDATED_AT`은 뒤 갱신에 덮이므로 따로 둔다 (DC-70 A).'),
  ('MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID','수기 배송 완료 입력 관리자 ID','Manual Delivery Input Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`',
   '배송 완료를 넣은 관리자 (`SYS_ADMIN_USER.ADMIN_USER_ID` FK, DC-196 A). `UPDATED_BY`는 뒤 갱신에 덮이므로 따로 둔다 (DC-70 A).'),
 ]),
 ('일시', [
  ('WAYBILL_ISSUED_AT','운송장 발번 일시','Tracking Number Issued At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
  ('PICKED_UP_AT','집화 일시','Picked Up At',TS,'Y','','','택배사 책임이 시작되는 때 (택배 표준약관 20조).'),
  ('OUT_FOR_DELIVERY_AT','배송 출발 일시','Out for Delivery At',TS,'Y','','','고객 알림 시점 (세부 4-11).'),
  ('EXPECTED_DELIVERY_DT','도착 예정일','Expected Delivery Date (Recalculated)','DATE','Y','','',
   '집화 일자 + 기본 일수(일반 2일, 도서산간 3일, 택배 표준약관 14조). 택배 집화가 없는 날은 영업일 달력의 택배 집화 가능 여부로 건너뛴다 (DC-26 A). 고객에게 약속한 날은 요청에 있다 (세부 1-24). '
    '1차에는 추적 이벤트가 없어 출발 확정 트랜잭션이 출고 출발 일자(`DLV_SHIPMENT.SHIPPED_AT`)를 집화 일자 대신 써서 채우고, 2차에 집화 이벤트가 오면 집화 일자로 다시 계산한다 (DC-231 A).'),
 ]),
 ('상자', [
  cd('BOX_SIZE_CD','박스 규격 코드','Box Size Code',desc='창고가 실제로 쓴 박스다. 포장 때 WMS가 넣고 운임표 조회와 택배사 청구 대사의 근거다. '
     '상품의 스타일·SKU 박스 규격(`PRD_STYLE_SALE_DETAIL.BOX_SIZE_CD`, SKU 예외 `PRD_SKU.BOX_SIZE_CD`)은 창고가 박스를 고를 때 쓰는 추천값이고 여기에 복사하지 않는다. 값 목록은 상품 코드 그룹을 함께 쓴다 (상품 34 B·PC-149 B·PC-220 A, DC-178 A).'),
  ('WEIGHT_GRAM_VAL','실측 무게','Measured Weight (Grams)','INT','Y','','CK (> 0)','창고가 포장할 때 잰다. NULL이면 통과. 2차에는 창고 포장 확인 기록 `SCM_PACK_VERIFICATION`의 마지막 확인 무게 사본이고 그 확인 트랜잭션에서 함께 쓴다(매일 검증이 대조, DC-225 A, 창고 WC-164 A).'),
  amt('DECLARED_VALUE_AMT','신고 가액','Declared Value',
      '담긴 상품의 판매가 합계가 기준 금액(정책값 `DELIVERY_POLICY.DECLARED_VALUE_THRESHOLD`, 지금 50만 원)을 넘는 박스만 채운다. 비우면 택배사 기본 한도(50만 원)로 배상받는다 (DC-10 B, 택배 표준약관 22조). '
      '300만 원을 넘으면 택배사가 수탁을 거절할 수 있어 포장을 나눈다 (약관 12조, 세부 1-7). [확인 필요: 신고 가액 할증 기준, 택배사 계약] '
      '줄별 금액은 두지 않는다: 주문 줄은 주문 상품 판매가 스냅샷 × 담은 수량, 비주문 줄은 송장 발번 일시 기준 상품 가격 이력(`PRD_PRICE_HIST`) × 담은 수량으로 계산한다 (DC-80 B).', null='Y', d='', ck='CK (> 0)'),
 ]),
 ('포장 확인', [
  ('PACK_VERIFIED_AT','포장 확인 일시','Box Packing Verified At',TS,'Y','','',
   '박스를 닫으며 담긴 상품과 수량을 확인한 시각. 출발 전에 채운다 (애플리케이션). 박스 단위 결과만 두고, 줄별 스캔 내역은 WMS 몫이다 (DC-77 B, 3-1 A). 포장 확인 3개는 모두 NULL이거나 모두 NOT NULL (CK). 출발 대기 중 운송장 상품의 담은 수량을 고치거나 줄을 더하거나 지우는 트랜잭션에서 포장 확인 3개를 함께 비워 다시 검수해야 출발하게 한다 (DC-155 A, 애플리케이션 규칙). 2차에는 포장 확인 3개가 창고 포장 확인 기록의 마지막 확인 행 사본이다(같은 트랜잭션, 매일 검증 대조, DC-225 A).'),
  ('PACK_VERIFIED_BY_ADMIN_USER_ID','포장 확인 관리자 ID','Box Packing Verifier Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`',
   '확인한 창고 작업자. 자체 창고 인력은 관리자 계정(창고 역할 RBAC)이다 (DC-83 A, 선행 16). `SYS_ADMIN_USER.ADMIN_USER_ID` FK (DC-196 A). 미수령 확정(DC-73 B)의 근거로 읽는다.'),
  cd('PACK_VERIFICATION_METHOD_CD','포장 확인 방식 코드','Box Packing Verification Method Code','Y',
     desc='바코드 검수 / 수기 실물 확인. 박스 안 줄 중 하나라도 수기로 셌으면 수기 (DC-77 B).'),
 ]),
 ('운임', [
  fk('COURIER_RATE_ID','적용 택배 운임표 ID','Applied Courier Rate Identifier','DLV_COURIER_RATE','Y','',
     '포장할 때 박스 규격·지역·서비스 유형과 출고·회수 구분 = 출고(`SHIP`)로 고른 행 (DC-11 A, DC-17 A, DC-91 A). 운임표는 마스터라 FK를 건다.'),
  amt('BASE_FREIGHT_AMT','기본 운임','Base Freight Amount (Payable to Courier)','운임표에서 복사한다. 고객이 낸 배송비는 주문에 있다 (주문 6-6 A).', null='Y', d=''),
  amt('SURCHARGE_FREIGHT_AMT','할증 운임','Surcharge Freight Amount (Remote Area)','운임표에서 복사한다.', null='Y', d=''),
  cd('FREIGHT_BEARER_CD','운임 부담 주체 코드','Freight Bearer Code','Y',
     desc='운임을 누가 내는지 (전자상거래법 18조 9·10항). 출고는 회사, 반품 회수 운임은 회수 운송장의 같은 컬럼에 둔다. 고객에게 받은 반품 배송비 금액은 클레임에 둔다 (DC-11 A).'),
 ]),
 ('예외 수동 처리', [
  cd('SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD','출고 운송장 예외 수동 처리 사유 코드','Waybill Exception Manual Handling Reason Code','Y',n=40,
     desc='출고 요청과 같은 방식 (DC-25 A). 정렬은 `ATTR2` 그룹 순 (`LEGAL_DEADLINE`, `CUSTOMER_PROMISE`, `EXTERNAL_SYNC`, `OTHER`).'),
  ('MANUAL_CHECK_FLAGGED_AT','예외 수동 처리 대상 표시 일시','Exception Manual Handling Flagged At',TS,'Y','','','사유 코드와 함께 채운다 (CK).'),
  ('MANUAL_CHECK_RESOLVED_AT','예외 수동 처리 완료 일시','Exception Manual Handling Resolved At',TS,'Y','','','NULL이면 미처리 (표시 일시가 있을 때).'),
 ]),
 ('동시 갱신', [rowver('행 버전')]),
 ],
 idx=['IX `SHIPMENT_ID`, `EXTERNAL_VENDOR_ID`, `COURIER_RATE_ID` (FK)', 'IX `MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID`, `PACK_VERIFIED_BY_ADMIN_USER_ID` (FK → `SYS_ADMIN_USER`, MySQL이 FK에 요구하는 인덱스, DC-196 A)',
      'IX (`SHIPMENT_WAYBILL_STATUS_CD`, `STATUS_EVENT_OCCURRED_AT`) (추적 멈춤 감지, 세부 4-10)',
      'IX `IX_DLV_SHIPMENT_WAYBILL_MANUAL_CHECK_OPEN` (함수 인덱스, 출고 요청과 같은 식)'],
 check=['상태가 배송 완료이면 `DELIVERED_AT` NOT NULL. `DELIVERED_AT`이 NULL이면 근거 코드·위치·수령 방법·인도 증빙 참조값도 NULL (DC-138 A)',
        '`MANUAL_DELIVERY_BASIS_CN`, `MANUAL_DELIVERY_INPUT_AT`, `MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID`는 모두 NULL이거나 모두 NOT NULL이고, NOT NULL이면 `DELIVERED_AT` NOT NULL (DC-70 A)',
        '`COURIER_RATE_ID`, `BASE_FREIGHT_AMT`, `SURCHARGE_FREIGHT_AMT`, `FREIGHT_BEARER_CD`는 모두 NULL이거나 모두 NOT NULL (포장 전에는 NULL)',
        '`PACK_VERIFIED_AT`, `PACK_VERIFIED_BY_ADMIN_USER_ID`, `PACK_VERIFICATION_METHOD_CD`는 모두 NULL이거나 모두 NOT NULL (DC-77 B)',
        '예외 수동 처리: 출고 요청과 같은 규칙'])

# =========================================================== 5. 운송장 상품
table(t='DLV_SHIPMENT_WAYBILL_ITEM', ko='출고 운송장 상품 (어느 박스에 무엇을 몇 개)', en='Shipment Waybill Item',
 desc='박스 1개에 담은 요청 상품과 수량. 합포장이면 여러 요청의 상품이 한 박스에 들어가고, 주문별 구분은 이 행으로 남는다 (DC-24 B). 키는 단순 연결처럼 복합 PK다 (DC-15 A, 선행 1). '
      '박스 × 상품 줄에서만 생기는 사실(고객이 받지 못한 수량과 원인, 출고에 쓴 재고 확보, 다시 보낸 수량, 다시 보내지 않고 취소한 수량, 반송으로 돌아온 수량과 확정, 창고에서 찾아 되돌린 수량)을 함께 둔다 (DC-72 A, DC-73 B, DC-75 A, DC-103 C, DC-104 A, DC-123 A~DC-128 A). 상품명·옵션은 주문 상품 스냅샷, 명세서 순서는 요청 상품 식별 번호 순이다 (DC-79 C).',
 basis='1-1 B, DC-8 A, DC-15 A, DC-24 B, DC-64 A, DC-68 A, DC-72 A, DC-73 B, DC-75 A, DC-76 B, DC-78 B, DC-79 C, DC-82 A, DC-103 C·재확인 B, DC-104 A, DC-105 A, DC-123 A~DC-128 A, 재고 IC-285 A, 재고 IC-286 A, 선행 1, DC-175 A, DC-177 A',
 pk='복합 PK (`SHIPMENT_WAYBILL_ID`, `SHIPMENT_REQUEST_ITEM_ID`), `AUTO_INCREMENT` 없음', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 운송장과 함께 지운다',
 cols=[
 ('식별', [
  fk('SHIPMENT_WAYBILL_ID','출고 운송장 ID','Waybill Identifier','DLV_SHIPMENT_WAYBILL','N','PK1'),
  fk('SHIPMENT_REQUEST_ITEM_ID','출고 요청 상품 ID','Shipment Request Item Identifier','DLV_SHIPMENT_REQUEST_ITEM','N','PK2',
     '한 박스에 같은 요청 상품은 한 행이다.'),
 ]),
 ('수량', [
  qty('PACKED_QTY','포장 수량','Packed Quantity',
      '요청 상품 `SHIPPED_QTY`는 출발한 출고의 유효 운송장의 이 값 합계, `PACKED_TOTAL_QTY`는 출발 대기를 포함한 유효 운송장의 이 값 합계다 (DC-64 A, DC-111 A). 출발 대기 중 정정은 작업 중 값을 고치는 것이라 이력 컬럼을 두지 않고 관리자 작업 로그에 남긴다 (DC-78 B). 정정하면 같은 트랜잭션에서 운송장의 포장 확인 3개를 비운다 (DC-155 A). '
      '출발 뒤에는 고치지 않는다. 받지 못한 수량은 확정 미수령 수량으로 따로 둔다 (DC-37 A).',d='',ck='CK (>= 1)'),
  ('NET_DELIVERED_QTY','실제 인도 수량','Net Delivered Quantity (Generated)','INT','Y','','생성 컬럼 (VIRTUAL)',
   '`GENERATED ALWAYS AS (PACKED_QTY - CONFIRMED_SHORTAGE_QTY) VIRTUAL`. 주문 상품 배송 완료 판정은 배송 완료 운송장의 이 값 합계다. 재발송 박스도 세되 재발송 근거가 훼손 대체인 줄은 빼고, 훼손 수량은 빼지 않는다 (DC-72 A, DC-106 A, DC-68 A 변경).'),
  ('NET_SHIPPED_QTY','실제 출발 수량','Net Shipped Quantity (Generated)','INT','Y','','생성 컬럼 (VIRTUAL)',
   '`GENERATED ALWAYS AS (PACKED_QTY - SHIPMENT_REVERSED_QTY) VIRTUAL`. 박스에 실제로 실려 떠난 수량. 담은 수량과 요청 상품 출고 수량은 박스 기록이라 고치지 않는다 (DC-126 A, DC-37 A).'),
 ]),
 ('미수령·훼손 확정', [
  qty('CONFIRMED_SHORTAGE_QTY','확정 미수령 수량','Confirmed Shortage Quantity',
      '창고 포장 누락이나 운송 중 일부 분실로 고객이 이 박스에서 받지 못한 것으로 확정한 수량. 확정 전과 누락 없음은 0. 접수나 재발송 요청만으로는 바꾸지 않는다 (DC-73 B, DC-72 A). 고객 신고 접수(일시·신고 수량)는 고객센터 문의 기록에 둔다. '
      '배송 완료 뒤 확정하면 같은 트랜잭션에서 담긴 주문 상품의 배송 완료를 다시 판정한다: 구매 확정 전이고 실제 인도 수량이 필요 수량에 못 미치면 주문 상품을 출고로 되돌리는 정정(배송 완료 일시를 비움, 주문 넘김), 구매 확정 뒤이면 되돌리지 않고 운송장을 예외 수동 처리(구매 확정 뒤 미수령 확정)로 올린다 (DC-152 A). '
      '이 트랜잭션은 운송장에 담긴 주문들의 주문 행을 주문 ID 순으로, 이어 주문 상품 상세 행을 ID 순으로 `FOR UPDATE` 잠그고 구매 확정 여부를 다시 읽은 뒤 이 행을 고친다(잠금 순서 주문 → 주문 상품 상세 → 배송, 주문 OC-301 A와 같음, DC-156 A, DC-159 A). '
      '다시 확정해 수량이 줄어도 같은 판정을 하고, 실제 인도 수량이 필요 수량을 다시 채우면 배송 완료로 바꾸며 배송 완료 일시는 판정에 든 마지막 운송장의 배송 완료 일시다(주문 넘김). 재발송 요청이 이미 있으면 재발송 수량 캐시 CK가 줄이는 것을 막는다 (DC-160 A). '
      '확정할 때마다 고치기 전 값을 같은 트랜잭션에서 직전 확정 미수령 수량에 넣는다 (DC-162 A).'),
  qty('PREVIOUS_CONFIRMED_SHORTAGE_QTY','직전 확정 미수령 수량','Previous Confirmed Shortage Quantity',
      '미수령을 확정(다시 확정 포함)하는 트랜잭션에서 고치기 전 확정 미수령 수량을 넣는다. 처음 확정이면 0. 덮어쓰기(DC-73 B)는 그대로이고 바로 앞 값 하나만 남는다. '
      '주문 매일 검증은 주문 상태 이력의 미수령 재확정 근거(운송장 `SHORTAGE_RECONFIRM_SHIPMENT_WAYBILL_ID`, 출고 요청 상품 `SHORTAGE_RECONFIRM_SHIPMENT_REQUEST_ITEM_ID`)가 가리키는 이 줄을 대조한다. 이 줄의 `SHORTAGE_DAMAGE_CONFIRMED_AT`이 이력의 확정 일시 사본 `SHORTAGE_RECONFIRMED_AT`(기록 일시와 같은 처리 시각)과 같으면 확정 미수령 − 이 값 = 이력의 증감 수량 `SHORTAGE_DELTA_QTY`(되돌림 1 이상, 복귀 −1 이하)인지 보고, '
      '다르면(그 뒤 다시 확정) 대조 불가로 집계해 보고한다(사람이 작업 로그로 확인). 복귀 행의 배송 완료 일시와 판정 추가 수량은 판정 근거 운송장(마지막 기여 운송장)과 판정식으로 대조하므로, 분할 배송이면 증감 근거 줄과 다른 운송장일 수 있다 (DC-162 A, DC-163 A, DC-164 재확인 A, 주문 OC-313 A). '
      '예: W1 2벌·W2 1벌(12-03, 12-05 배송 완료)에서 12-08 10:00 W1 미수령 0 → 1(이 값 0)로 되돌림 행 증감 1, 12-09 11:00 W1 1 → 0(이 값 1)으로 복귀 행 증감 −1·재확정 근거 W1·판정 근거 W2·배송 완료 일시 12-05. 그 사이 15:00에 W1을 다시 확정했다면 10:00 행은 대조 불가.'),
  qty('CONFIRMED_DAMAGED_QTY','확정 훼손 수량','Confirmed Damaged Quantity',
      '받았지만 훼손으로 쓸 수 없다고 확정한 수량. 배송 완료 판정에서는 빼지 않는다 (받은 날 기준). 사고 배상 청구와 재발송 수량의 근거 (DC-73 B).'),
  ('SHORTAGE_DAMAGE_CONFIRMED_AT','미수령·훼손 확정 일시','Shortage / Damage Confirmed At',TS,'Y','','',
   '조사 결과를 확정한 시각. 0개(누락 없음)로 종결해도 채운다. 확정 4개(일시, 관리자, 원인, 근거)는 모두 NULL이거나 모두 NOT NULL (CK) (DC-73 B). '
   '확정 트랜잭션이 주문 상태 이력 행(되돌림, 복귀)을 쓰면 처리 시각 하나를 이 값과 그 행의 기록 일시 `CREATED_AT`에 함께 넣는다. 주문 이력의 확정 일시 사본 `SHORTAGE_RECONFIRMED_AT`도 같은 값이고, 주문 매일 검증이 이 줄의 값과 사본이 같은지로 그 뒤 다시 확정했는지 가린다 (DC-163 A, DC-164 재확인 A, 주문 OC-313 A).'),
  ('SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID','미수령·훼손 확정 관리자 ID','Shortage / Damage Confirming Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`',
   '조사 결과를 확정한 관리자 (`SYS_ADMIN_USER.ADMIN_USER_ID` FK, DC-196 A). 다시 확정하면 덮어쓰고 경위는 관리자 작업 로그에 남긴다 (DC-73 B).'),
  cd('SHORTAGE_CAUSE_CD','미수령 원인 코드','Shortage Cause Code','Y',n=30,
     desc='창고 포장 누락 / 운송 중 일부 분실 / 누락 없음 (DC-73 B). 확정하면 반드시 채우고, 미수령 수량이 0이면 누락 없음, 1 이상이면 다른 두 값 중 하나 (CK). 운송 중 훼손은 훼손 원인 코드로 옮겼다 (DC-125 A).'),
  cd('DAMAGE_CAUSE_CD','훼손 원인 코드','Damage Cause Code','Y',n=30,
     desc='운송 중 훼손 / 창고 포장 불량 / 기타. 확정 훼손 수량이 1 이상이면 NOT NULL, 0이면 NULL (CK). 운송 중 훼손만 택배사 배상 청구 대상이고, 창고 포장 불량은 창고 귀책이다 (DC-125 A).'),
  fk('WAYBILL_ACCIDENT_ID','원인 배송 사고 ID','Shortage / Damage Source Delivery Accident Identifier','DLV_WAYBILL_ACCIDENT','Y','',
     '미수령 원인이 운송 중 일부 분실이거나 훼손 원인이 운송 중 훼손일 때 이 줄을 배상 청구 대상으로 삼는 배송 사고. 둘 다 아니면 NULL (CK, 확정 전이면 통과, DC-125 A로 바뀜). '
     '운송 중 원인일 때 NOT NULL인지는 사고 행을 만든 뒤 애플리케이션이 검사한다(미수령 확정이 사고 접수보다 먼저 될 수 있음). 같은 운송장의 사고인지도 애플리케이션이 검사한다. '
     '한 줄에 사고 1건만 연결한다. 사고 테이블이 2차라 컬럼은 1차, FK 제약은 2차 (DC-105 A, 1차-6 A).'),
  ('SHORTAGE_DAMAGE_CONFIRMATION_BASIS_CN','미수령·훼손 확정 근거','Shortage / Damage Confirmation Basis','VARCHAR(167)','Y','','',
   '예: "박스 포장 확인 기록(바코드 검수)과 실측 무게 2,350g 대조로 니트 1벌 누락". 운송장 행과 함께 5년 보존되어 공급 증명에 쓴다 (DC-73 B, 전자상거래법 17조 5항).'),
 ]),
 ('재발송·반송', [
  qty('SHORTAGE_RESHIPMENT_REQUEST_QTY','미수령 보충 재발송 요청 수량 (캐시)','Shortage Recovery Reshipped Quantity',
      '이 줄을 원래 행으로 가리키고 재발송 근거가 미수령 보충인 요청 상품의 살아 있는 수량(요청 − 결품 − 취소 − 취소 대기) 합계 캐시 (DC-123 A, DC-124 A, DC-103 C를 바꿈). '
      '재발송 요청 상품을 만들거나 그 줄을 결품·취소·취소 대기로 바꾸는 트랜잭션에서 이 행을 `ROW_VER`로 잠그고 고친다. CK `<= CONFIRMED_SHORTAGE_QTY`.'),
  qty('DAMAGE_RESHIPMENT_REQUEST_QTY','훼손 대체 재발송 요청 수량 (캐시)','Damage Replacement Reshipped Quantity',
      '재발송 근거가 훼손 대체인 요청 상품의 살아 있는 수량 합계 캐시. 고치는 방식은 미수령 보충 재발송 수량과 같다. CK `<= CONFIRMED_DAMAGED_QTY` (DC-123 A, DC-124 A).'),
  qty('WHOLE_BOX_RESHIPMENT_REQUEST_QTY','박스 전체 재발송 요청 수량 (캐시)','Whole Box Reshipped Quantity',
      '반송 재발송과 박스 전체 분실 사고 재발송 요청 상품의 살아 있는 수량 합계 캐시 (DC-124 A). 박스 전체 분실은 운송장 상태(분실)와 사고 행으로 정해져 줄별 미수령 확정을 하지 않는다. '
      '어느 캐시에 셀지는 재발송 요청 상품의 재발송 근거 코드가 정한다: 박스 전체이면 이 컬럼, 미수령 보충·훼손 대체이면 그 근거의 캐시 (DC-106 A, DC-123 A). '
      'CK `<= PACKED_QTY`, 세 캐시와 재발송 대신 취소 수량의 합 `<= PACKED_QTY` (DC-103 재확인 B, DC-128 A).'),
  qty('CANCELED_INSTEAD_OF_RESHIPMENT_QTY','재발송 대신 취소 수량','Canceled instead of Reshipment Quantity',
      '받지 못한 수량(미수령, 훼손, 박스 전체 분실·반송) 중 다시 보내지 않고 주문 취소·환급으로 끝낸 수량. 주문 취소 수량을 늘리는 같은 트랜잭션에서 이 행을 `ROW_VER`로 잠그고 늘린다. '
      '박스 유형별 상한(일부 미수령이면 확정 미수령 + 확정 훼손 안, 박스 전체면 담은 수량 안)은 애플리케이션이 검사한다 (DC-128 A, DC-33 A).'),
  ('COURIER_RETURNED_QTY','반송 입고 수량','Returned-to-Warehouse Quantity',QTY,'Y','','CK (>= 0, <= `PACKED_QTY`)',
   '반송 완료된 박스에서 이 줄의 상품이 창고로 돌아온 수량. 반송이 아니면 NULL. 반송 완료 처리 때 담은 수량으로 채우고, WMS가 센 결과가 다르면 정정한다(정정 경위는 관리자 작업 로그). '
   '합포장 박스에 같은 SKU가 두 주문으로 들어 있어도 주문 상품 줄별로 남아, 반송 재발송을 하지 않을 때의 취소·환급 수량과 반송 재발송 수량의 근거가 된다 (DC-104 A, DC-33 A). '
   '재고 원장의 반송 입고는 운송장 + SKU 단위다 (재고 IC-94 A). 임시값인지 확정값인지는 반송 수량 상태가 가른다 (DC-127 A).'),
 ]),
 ('반송 수량 확정', [
  cd('COURIER_RETURNED_QTY_STATUS_CD','반송 수량 상태 코드','Returned Quantity Status Code','Y',n=30,
     desc='임시(반송 완료 때 담은 수량으로 넣음) / 배정 대기(창고 계수가 달라 합포장 줄별 배정을 기다림) / 확정. 반송 입고 수량과 함께 NULL / NOT NULL (CK). 반송 재발송·취소 환급은 확정된 줄만 진행한다(애플리케이션 검사) (DC-127 A).'),
  ('COURIER_RETURNED_QTY_CONFIRMED_AT','반송 수량 확정 일시','Returned Quantity Confirmed At',TS,'Y','','','상태가 확정이면 NOT NULL, 다른 상태이면 NULL (CK, DC-127 A).'),
  ('COURIER_RETURNED_QTY_CONFIRMED_BY_ADMIN_USER_ID','반송 수량 확정 관리자 ID','Returned Quantity Confirming Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`',
   '확정한 관리자 (`SYS_ADMIN_USER.ADMIN_USER_ID` FK, DC-196 A). 확정 일시와 함께 NULL / NOT NULL. 운영 승인 배분의 승인 경위는 관리자 작업 로그에 남긴다 (DC-127 A).'),
  cd('COURIER_RETURN_ALLOCATION_BASIS_CD','반송 수량 배정 근거 코드','Returned Quantity Allocation Basis Code','Y',n=30,
     desc='전량 대조 일치 / 상품 라벨 식별 / 운영 승인 배분. 합포장 박스에 같은 SKU가 여러 주문으로 들어 있을 때 줄별 수량을 무엇으로 정했는지. 확정 일시와 함께 NULL / NOT NULL (CK, DC-127 A).'),
 ]),
 ('재고 확보', [
  ('STOCK_COMMITMENT_ID','출고 재고 확보 ID','Stock Commitment Used for Shipment Identifier',ID,'Y','','IX (FK 없음)',
   '창고 출발 트랜잭션에서 실제로 출고 수량을 줄인 재고 확보 (`INV_STOCK_COMMITMENT`). 값 참조: 확보 행은 따로 정한 삭제 순서로 지우므로 FK를 걸지 않는다 (재고 IC-431 A, IC-403 A로 파티션은 없어짐, DC-230 A). 출고 되돌림이 원래 확보를 이 값으로 찾는다 (재고 IC-285 A 넘김의 답). '
   '실물이 SKU인 행만 채우고, 사은품(확보 행 없음, 재고 IC-45 C)은 NULL. 회수 박스는 회수 운송장 상품이라 이 테이블에 없다 (DC-84 재확인 B). 출고 요청 상품에는 두지 않는다 (재고 IC-169 A 넘김의 답). 출발 전에는 재고가 출고 요청 원인으로 확보를 찾는다 (DC-75 A). '
   '출발 때 확보 → 현재고를 조인해 창고 = 출고 창고, SKU = 요청 상품 SKU인지 애플리케이션이 확인하고, 다르면 출발을 막고 예외로 남긴다. 현재고 ID는 따로 두지 않는다 (DC-76 B, 재고 IC-174 A).'),
 ]),
 ('출고 되돌림', [
  qty('SHIPMENT_REVERSED_QTY','출고 되돌림 수량 누계','Shipment Reversed Quantity (Found in Warehouse)',
      '창고 포장 누락으로 확정한 수량 중 창고에서 찾아 재고 출고 되돌림(원장 반대 행 `LEDGER_REV:`)을 한 수량의 누계. 재고 되돌림과 같은 트랜잭션에서 이 행을 `ROW_VER`로 잠그고 늘린다. '
      'CK `<= CONFIRMED_SHORTAGE_QTY`, 1 이상이면 미수령 원인이 창고 포장 누락. 담은 수량·요청 상품 출고 수량과 출고 누락 재발송은 그대로다 (DC-126 A, 재고 IC-286 A).'),
  ('LAST_SHIPMENT_REVERSED_AT','마지막 출고 되돌림 일시','Last Shipment Reversed At',TS,'Y','','',
   '되돌림 수량이 마지막으로 늘어난 시각. 되돌림 0이면 NULL, 1 이상이면 NOT NULL (CK, DC-126 A).'),
 ]),
 ('동시 갱신', [rowver('행 버전')]),
 ],
 idx=['IX `SHIPMENT_REQUEST_ITEM_ID` (FK, PK 두 번째 컬럼)', 'IX `STOCK_COMMITMENT_ID` (값 참조, 출고 되돌림 조회, DC-75 A)', 'IX `WAYBILL_ACCIDENT_ID` (FK, DC-105 A)', 'IX `SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID`, `COURIER_RETURNED_QTY_CONFIRMED_BY_ADMIN_USER_ID` (FK → `SYS_ADMIN_USER`, MySQL이 FK에 요구하는 인덱스, DC-196 A)',
       ('테이블 간 조건 (DC-175 A, DC-177 A): 묶음 불가 줄. 출고 요청 상품 `BUNDLE_DELIVERY_YN` = N인 줄이 든 운송장에는 그 줄 하나만 있다(송장 취소가 아닌 운송장). '
        '운송장 상품 줄을 더하는 트랜잭션과 포장 확인 트랜잭션에서 애플리케이션이 검사해 거부하고, 매일 검증 배치가 N 줄과 다른 줄이 같은 운송장에 있는 행을 찾는다. 예: 향수(N)와 니트를 한 박스에 담고 포장 확인을 누르면 거부')],
 check=['`CONFIRMED_SHORTAGE_QTY >= 0`, `CONFIRMED_DAMAGED_QTY >= 0`, `CONFIRMED_SHORTAGE_QTY + CONFIRMED_DAMAGED_QTY <= PACKED_QTY` (DC-73 B)',
        '`SHORTAGE_DAMAGE_CONFIRMED_AT`, `SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID`, `SHORTAGE_CAUSE_CD`, `SHORTAGE_DAMAGE_CONFIRMATION_BASIS_CN`는 모두 NULL이거나 모두 NOT NULL. 모두 NULL이면 두 수량과 `PREVIOUS_CONFIRMED_SHORTAGE_QTY`는 0 (DC-73 B, DC-162 A)',
        '`SHORTAGE_CAUSE_CD`가 NOT NULL이면: `CONFIRMED_SHORTAGE_QTY = 0`이면 `NO_SHORTAGE`, 1 이상이면 `NO_SHORTAGE`가 아님 (DC-125 A)',
        '`DAMAGE_CAUSE_CD`: `CONFIRMED_DAMAGED_QTY >= 1`이면 NOT NULL, 0이면 NULL (DC-125 A)',
        '재발송 캐시: `SHORTAGE_RESHIPMENT_REQUEST_QTY <= CONFIRMED_SHORTAGE_QTY`, `DAMAGE_RESHIPMENT_REQUEST_QTY <= CONFIRMED_DAMAGED_QTY`, `WHOLE_BOX_RESHIPMENT_REQUEST_QTY <= PACKED_QTY`, 모두 `>= 0` (DC-123 A, DC-103 재확인 B)',
        '`SHORTAGE_RESHIPMENT_REQUEST_QTY + DAMAGE_RESHIPMENT_REQUEST_QTY + WHOLE_BOX_RESHIPMENT_REQUEST_QTY + CANCELED_INSTEAD_OF_RESHIPMENT_QTY <= PACKED_QTY`, `CANCELED_INSTEAD_OF_RESHIPMENT_QTY >= 0` (DC-128 A)',
        '`COURIER_RETURNED_QTY >= 0 AND COURIER_RETURNED_QTY <= PACKED_QTY` (NULL이면 통과, 반송이 아닌 줄, DC-104 A)',
        '반송 수량 확정: `COURIER_RETURNED_QTY`와 `COURIER_RETURNED_QTY_STATUS_CD`는 둘 다 NULL이거나 둘 다 NOT NULL. 상태가 `FINALIZED`이면 확정 일시·관리자·배정 근거 모두 NOT NULL, 다른 상태이면 모두 NULL (DC-127 A)',
        '`WAYBILL_ACCIDENT_ID`: `SHORTAGE_CAUSE_CD = COURIER_PARTIAL_LOSS`도 `DAMAGE_CAUSE_CD = COURIER_DAMAGE`도 아니면 NULL (`SHORTAGE_CAUSE_CD`가 NULL이면 통과, DC-105 A, DC-125 A)',
        '`SHIPMENT_REVERSED_QTY >= 0`, `SHIPMENT_REVERSED_QTY <= CONFIRMED_SHORTAGE_QTY`, 1 이상이면 `SHORTAGE_CAUSE_CD = WAREHOUSE_OMISSION`이고 `LAST_SHIPMENT_REVERSED_AT` NOT NULL, 0이면 `LAST_SHIPMENT_REVERSED_AT` NULL (DC-126 A)'])

# =========================================================== 6. 추적 이벤트
table(t='DLV_SHIPMENT_TRACKING_EVENT', ko='배송 추적 이벤트 (출고 운송장 상태 이력)', en='Tracking Event',
 desc='택배사가 보낸 추적 이벤트 1건, 또는 관리자 정정·시스템 이벤트 1건. 운송장 상태 이력을 겸한다 (T-1 C). 웹훅을 받으면 바로 이 테이블에 쓰고(수신함 없음), 누락은 주기 조회로 보완한다 (DC-20 B). '
      '택배사 설명 원문은 두지 않는다 (DC-16 A, DC-19 A). 회수 운송장 이벤트는 회수 추적 이벤트 `DLV_PICKUP_TRACKING_EVENT`에 둔다 (DC-89 B). '
      '이벤트마다 중복 방지 키, 수신 경로·중복 수신, 상태 반영 판정, 정정 대상 구분·조치와 무효 표시, 배송 실패 사유·재배송, 수령 방법·인도 증빙을 둔다 (DC-132 A~DC-138 A).',
 basis='4-2 B, T-1 C, T-2 B, DC-9 A, DC-13 A, DC-14 B, DC-16 A, DC-19 A, DC-20 B, DC-89 B, DC-132 A~DC-138 A',
 pk='복합 PK (`TRACKING_EVENT_ID` `AUTO_INCREMENT`, `EVENT_OCCURRED_AT`): MySQL은 파티션 키가 PK에 들어가야 한다 (DC-102 A, 회원 C-236 A)', cache='-',
 delete='삭제하지 않음 (로그). 파티션 단위로 제거 (선행 4)',
 part=('월 단위 `RANGE COLUMNS` 파티션 (이벤트 발생 일시 `EVENT_OCCURRED_AT`, DC-100 A로 수신 일시에서 바꿈, DC-14 B, DC-28 A). '
        'Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고 기록한 달(추적 이벤트는 발생한 달)의 말일부터 12개월이 지난 파티션을 지우며(파티션 달 말일 + 12개월 < 오늘, DC-191 A, 배치 BT-30 A), 끝에 `MAXVALUE` 안전 파티션을 둔다 (DC-102 A, 회원 C-237 A)'),
 keep='이벤트가 발생한 달의 말일부터 12개월 (DC-14 B, DC-100 A, 기산 DC-191 A). 배송 사고의 택배사 책임이 1년이면 소멸한다 (택배 표준약관 25조). 공급 기록은 운송장의 일시·근거 컬럼으로 남는다',
 cols=[
 ('식별', [
  ('TRACKING_EVENT_ID','추적 이벤트 고유 식별 번호','Tracking Event Unique Identifier',ID,'N','','PK1','`AUTO_INCREMENT`.'),
  ('SHIPMENT_WAYBILL_ID','운송장 식별 번호','Waybill Identifier',ID,'N','','UK1, IX (FK 없음)','파티션 테이블이라 FK를 걸 수 없다 (MY-7 A, DC-100 A). 애플리케이션이 넣기 전에 운송장를 확인하고, 매일 검증 배치가 없는 운송장를 가리키는 행을 찾는다.'),
  ('EVENT_DEDUP_KEY_VAL','추적 이벤트 중복 방지 키','Tracking Event Deduplication Key','VARCHAR(128)','N','','UK2',
   '같은 이벤트를 한 번만 저장하는 키 (DC-133 A, DC-13 A·DC-101 A를 바꿈). 택배사 이벤트는 택배사 이벤트 식별값이 있으면 그 값, 없으면 "택배사 코드|초 단위로 맞춘 발생 일시|위치 코드|순번"으로 만든다. 수신 경로는 넣지 않아 웹훅과 주기 조회로 받은 같은 이벤트가 같은 키다. '
   '관리자 정정은 화면 제출 요청 키(다시 눌러도 같음), 시스템 이벤트는 "이벤트 종류|운송장"이다.'),
 ]),
 ('이벤트', [
  cd('EVENT_SOURCE_CD','이벤트 출처 코드','Event Source Code',desc='관리자가 배송 완료 등을 고치면 관리자 정정 이벤트를 쓴다 (T-1 C, 세부 4-9).'),
  ('COURIER_EVENT_CD','택배사 이벤트 원래 코드','Courier Raw Event Code','VARCHAR(30)','Y','','',
   '택배사가 보낸 값 그대로. 출처가 택배사이면 NOT NULL (CK). 우리 상태와의 대응은 공통코드 그룹 하나에 값으로 두고 `ATTR1`에 우리 상태 코드를 적는다 (T-2 B).'),
  cd('WAYBILL_STATUS_CD','대응 운송장 상태 코드','Mapped Waybill Status Code','Y',n=30,
     desc='대응이 없으면 NULL로 저장하고 운송장 예외 수동 처리(택배사 코드 대응 없음)로 올린다 (DC-20 B). 관리자 정정 행은 정정 뒤 운송장 상태(이벤트 무효면 다시 판정한 상태)다 (DC-136 A).'),
  yn('STATUS_APPLIED_YN','운송장 상태 반영 여부','Applied to Waybill Status Flag','N',
     '반영 판정이 반영일 때만 Y (CK, DC-134 A). 늦게 온 이벤트(발생 일시가 현재 상태 근거보다 앞섬)나 대응 없는 코드는 N (DC-13 A).'),
  ('EVENT_OCCURRED_AT','이벤트 발생 일시 (택배사 시각)','Event Occurred At (Courier Time)',TS,'N','','PK2, UK3',
   '파티션 키 (DC-100 A). 늦게 받은 옛 이벤트는 발생한 달 파티션에 들어간다. 관리자 정정 행은 정정한 실제 업무 시각(예: 11-21 10:00 배달)이고, 이벤트 무효 정정은 대상 이벤트의 발생 일시다. 입력 시각은 수신 일시와 `CREATED_AT`이다 (DC-135 A).'),
  ('RECEIVED_AT','이벤트 수신 일시','Event Received At',TS,'N','CURRENT_TIMESTAMP(6)','','처음 받은 시각. 다시 받으면 최근 중복 수신 일시에 남긴다 (DC-132 A).'),
  ('LOCATION_NM','이벤트 위치명 (영업소·터미널)','Event Location Name (Branch or Terminal)','VARCHAR(34)','Y','','',''),
  ('COURIER_LOCATION_CD','택배 영업소·터미널 코드','Courier Branch or Terminal Code','VARCHAR(40)','Y','','',
   '택배사가 주면 그대로. 이름이 같은 영업소를 가르고 이름이 바뀐 뒤에도 비교한다. 중복 방지 키에도 쓴다 (DC-138 A, DC-133 A).'),
 ]),
 ('상태 반영 판정', [
  cd('STATUS_DECISION_CD','운송장 상태 반영 판정 코드','Waybill Status Decision Code',n=30,
     desc='반영 / 변경 없음 / 지난 이벤트 / 대응 없음 / 취소 송장 / 허용 안 되는 변경 / 순서 확인 필요. 운송장 상태 갱신과 같은 트랜잭션에서 쓴다. 공통코드에 대응을 더하면 대응 없음만 골라 다시 판정한다 (DC-134 A).'),
  ('STATUS_DECIDED_AT','운송장 상태 판정 일시','Waybill Status Decided At',TS,'N','CURRENT_TIMESTAMP(6)','','다시 판정하면 마지막 판정 시각으로 고친다 (DC-134 A).'),
  cd('PREVIOUS_WAYBILL_STATUS_CD','판정 직전 운송장 상태 코드','Previous Waybill Status Code',n=30,
     desc='판정할 때 운송장의 상태. 예: 배송 완료인데 집화가 늦게 와 반영하지 않은 이유를 본다. 운송장 상태 코드 값 목록을 함께 쓴다(값을 더하면 값 목록 CK를 함께 고친다) (DC-134 A).'),
  ('INVALIDATED_AT','이벤트 무효 처리 일시','Event Invalidated At',TS,'Y','','',
   '관리자 정정(이벤트 무효, 발생 시각 수정)이 이 이벤트를 무효로 한 시각. 같은 트랜잭션에서 채우고, 다시 판정할 때 이 이벤트를 근거에서 뺀다 (DC-136 A).'),
 ]),
 ('정정', [
  cd('CORRECTION_TARGET_TYPE_CD','정정 대상 구분 코드','Correction Target Type Code','Y',n=30,
     desc='보존 중인 이벤트 / 운송장 기록. 1차 수기 배송 완료(DC-70 A)나 12개월이 지나 지운 이벤트처럼 가리킬 이벤트가 없으면 운송장 기록이고, 무엇을 보고 고쳤는지는 정정 사유에 쓴다. 관리자 정정이면 NOT NULL (CK, DC-135 A).'),
  ('CORRECTED_EVENT_ID','정정 대상 추적 이벤트 식별 번호','Corrected Tracking Event Identifier',ID,'Y','','IX (FK 없음)',
   '대상이 보존 이벤트이면 NOT NULL, 운송장 기록이면 NULL (CK, DC-135 A). 파티션 테이블이라 자기 참조 FK를 걸 수 없어 값으로만 둔다 (MY-7 A).'),
  ('CORRECTED_EVENT_OCCURRED_AT','정정 대상 이벤트 발생 일시','Corrected Event Occurred At',TS,'Y','','',
   '정정 대상 ID와 함께 NULL / NOT NULL. PK가 (ID, 발생 일시)라 대상을 그 달 파티션에서 바로 찾는다 (DC-135 A).'),
  cd('CORRECTION_ACTION_CD','정정 조치 코드','Correction Action Code','Y',n=30,
     desc='상태 변경 / 발생 시각 수정 / 이벤트 무효. 관리자 정정이면 NOT NULL. 이벤트 무효는 대상이 보존 이벤트일 때만 (CK). 이벤트 무효·발생 시각 수정은 원래 이벤트의 무효 처리 일시를 같은 트랜잭션에서 채운다 (DC-136 A).'),
  ('CORRECTION_REASON_CN','정정 사유','Correction Reason','VARCHAR(167)','Y','','','관리자 정정이면 NOT NULL (CK).'),
  ('CORRECTION_EVIDENCE_REF_VAL','정정 근거 문서 참조값','Correction Evidence Reference Value','VARCHAR(100)','Y','','',
   '택배사 확인서 번호 등 근거 문서를 찾는 값. 선택. 관리자 정정이 아니면 NULL (CK, DC-136 A).'),
 ]),
 ('배송 실패·인도 증빙', [
  ('COURIER_FAILURE_REASON_CD','택배사 실패 사유 원래 코드','Courier Raw Failure Reason Code','VARCHAR(50)','Y','','','택배사가 실패 사유를 따로 주면 그대로 (DC-137 A).'),
  cd('DELIVERY_FAILURE_REASON_CD','배송 실패 사유 코드','Delivery Failure Reason Code','Y',n=30,
     desc='원래 사유를 공통코드 값과 `ATTR1` 대응으로 바꾼 값(T-2 B 방식). 주소 확인 필요이면 운송장 예외 수동 처리(배송지 확인 필요)로 올린다 (DC-137 A).'),
  ('DELIVERY_ATTEMPT_NO','배달 시도 차수','Delivery Attempt Number','INT','Y','','CK (>= 1)','택배사가 주면 그대로. 첫 부재와 두 번째 부재를 가른다. NULL이면 통과 (DC-137 A).'),
  ('REDELIVERY_SCHEDULED_DT','재배송 예정 일자','Redelivery Scheduled Date','DATE','Y','','','택배사가 재배송 날짜를 알리면 저장. 고객 안내에 쓴다 (DC-137 A).'),
  cd('RECEIPT_METHOD_CD','수령 방법 코드','Receipt Method Code','Y',
     desc='배송 완료 이벤트에 택배사가 주면 그대로. 운송장 수령 방법과 같은 값 목록이고, 배송 완료로 판정하면 운송장에 복사한다 (DC-138 A, DC-9 A).'),
  ('DELIVERY_PROOF_REF_VAL','택배사 인도 증빙 참조값','Courier Delivery Proof Reference Value','VARCHAR(100)','Y','','',
   '예: 인도 확인서 번호. 배송 완료로 판정하면 운송장 `DELIVERY_EVIDENCE_PROOF_REF_VAL`에 복사해 5년 남긴다 (DC-138 A, 전자상거래법 17조 5항).'),
 ]),
 ('수신·중복', [
  cd('COURIER_INGEST_CHANNEL_CD','택배사 이벤트 최초 수신 경로 코드','Courier Event First Ingest Channel Code','Y',n=30,
     desc='웹훅 / 주기 조회. 출처가 택배사이면 NOT NULL, 아니면 NULL (CK). 첫 경로가 주기 조회인 이벤트 수가 웹훅이 놓친 수다 (DC-132 A, DC-20 B).'),
  ('COURIER_EVENT_ID_VAL','택배사 이벤트 식별값','Courier Event Identifier Value','VARCHAR(100)','Y','','IX',
   '택배사가 주면 그대로 [확인 필요: 택배사 API]. 같은 식별값인데 발생 일시가 다르게 오면 저장하지 않고 운송장 예외 수동 처리(택배사 대사 불일치)로 올린다 (DC-133 A).'),
  ('COURIER_EVENT_SEQUENCE_NO','택배사 이벤트 순번','Courier Event Sequence Number','BIGINT','Y','','','택배사가 송장 안 순서를 주면 그대로. 같은 시각 이벤트의 선후를 정하고 중복 방지 키에 쓴다 (DC-133 A).'),
  ('SOURCE_INTERFACE_LOG_ID','최초 수신 연동 로그 식별 번호','Source Courier Interface Log Identifier',ID,'Y','','',
   '이 이벤트가 처음 나온 웹훅 수신·추적 조회의 연동 로그 (`DLV_COURIER_INTERFACE_LOG`, 파티션 테이블이라 FK 없는 값). 출처가 택배사가 아니면 NULL (DC-132 A).'),
  ('SOURCE_INTERFACE_REQUESTED_AT','최초 수신 연동 로그 요청 일시','Source Courier Interface Log Requested At',TS,'Y','','','연동 로그 복합 PK의 두 번째 값. 로그 식별 번호와 함께 NULL / NOT NULL (CK, DC-132 A).'),
  ('DUPLICATE_RECEIVED_CNT','중복 수신 횟수','Duplicate Received Count','INT','N','0','CK (>= 0)',
   '같은 중복 방지 키로 다시 받은 횟수. 새 행 대신 이 값과 최근 중복 수신 일시를 고친다 (DC-132 A).'),
  ('LAST_DUPLICATE_RECEIVED_AT','최근 중복 수신 일시','Last Duplicate Received At',TS,'Y','','','중복 수신 횟수가 0이면 NULL, 1 이상이면 NOT NULL (CK, DC-132 A).'),
 ]),
 ],
 idx=['UK (`SHIPMENT_WAYBILL_ID`, `EVENT_DEDUP_KEY_VAL`, `EVENT_OCCURRED_AT`) (중복 수신 방지). 파티션 키 `EVENT_OCCURRED_AT`이 들어 있어 파티션 테이블에 걸 수 있다 (DC-133 A, DC-100 A, DC-13 A·DC-101 A의 함수 UK를 바꿈)',
      'IX (`SHIPMENT_WAYBILL_ID`, `COURIER_EVENT_ID_VAL`) (같은 식별값 시각 변경 감지, DC-133 A)', 'IX `CORRECTED_EVENT_ID`', 'IX (`STATUS_DECISION_CD`, `RECEIVED_AT`) (대응 없는 코드 다시 판정·감시, DC-134 A)'],
 check=['출처가 택배사이면 `COURIER_EVENT_CD`, `COURIER_INGEST_CHANNEL_CD` NOT NULL. 다른 출처이면 `COURIER_INGEST_CHANNEL_CD`, `SOURCE_INTERFACE_LOG_ID`, `SOURCE_INTERFACE_REQUESTED_AT` NULL (DC-132 A)',
        '`SOURCE_INTERFACE_LOG_ID`, `SOURCE_INTERFACE_REQUESTED_AT`는 둘 다 NULL이거나 둘 다 NOT NULL. `DUPLICATE_RECEIVED_CNT = 0`이면 `LAST_DUPLICATE_RECEIVED_AT` NULL, 1 이상이면 NOT NULL (DC-132 A)',
        '`STATUS_APPLIED_YN = Y`이면 `STATUS_DECISION_CD = APPLIED`이고 반대도 같다. `WAYBILL_STATUS_CD`가 NULL이면 `STATUS_APPLIED_YN = N`. 출처가 택배사이고 `WAYBILL_STATUS_CD`가 NULL이면 `STATUS_DECISION_CD = UNMAPPED_CODE`이고 반대도 같다 (DC-134 A)',
        '출처가 관리자 정정이면 `CORRECTION_TARGET_TYPE_CD`, `CORRECTION_ACTION_CD`, `CORRECTION_REASON_CN` NOT NULL. 다른 출처이면 정정 6개(대상 구분, 대상 ID, 대상 발생 일시, 조치, 사유, 근거 참조값) 모두 NULL (DC-135 A, DC-136 A)',
        '`CORRECTION_TARGET_TYPE_CD = STORED_EVENT`이면 `CORRECTED_EVENT_ID`, `CORRECTED_EVENT_OCCURRED_AT` NOT NULL, `WAYBILL_RECORD`이면 둘 다 NULL (NULL이면 통과). `CORRECTION_ACTION_CD = INVALIDATE_EVENT`이면 `CORRECTION_TARGET_TYPE_CD = STORED_EVENT` (DC-135 A, DC-136 A)',
        '`WAYBILL_STATUS_CD`가 NOT NULL이고 `DELIVERY_FAILED`이 아니면 `COURIER_FAILURE_REASON_CD`, `DELIVERY_FAILURE_REASON_CD`, `DELIVERY_ATTEMPT_NO`, `REDELIVERY_SCHEDULED_DT` 모두 NULL (대응 상태가 NULL이면 통과, DC-137 A)',
        '`WAYBILL_STATUS_CD`가 NOT NULL이고 `DELIVERED`가 아니면 `RECEIPT_METHOD_CD`, `DELIVERY_PROOF_REF_VAL` NULL (대응 상태가 NULL이면 통과, DC-138 A)'])

# =========================================================== 7. 배송 사고
# 배송 사고 보강 (2026-12-12 DC-207~DC-222, 출고·회수 같은 모양 DC-89 B·DC-222 A)
def _acc_groups(pickup):
    who = '회수 ' if pickup else ''
    return [
 ('사고', [
  cd('ACCIDENT_TYPE_CD','배송 사고 유형 코드','Delivery Accident Type Code',n=30,
     desc='택배 표준약관 18조.' + (' 출고 배송 사고와 같은 값 목록.' if pickup else '')),
  cd('ACCIDENT_STATUS_CD','배송 사고 처리 상태 코드','Delivery Accident Status Code',n=30,
     desc='진행 단계만 담는다: 접수 → 택배사 통지 → 택배사 접수 확인 → 배상 청구 → 배상 결정 → 종결. '
          '택배사가 얼마를 인정했는지는 배상 결정 코드, 왜 닫았는지는 종결 사유에 둔다 (DC-210 A). 전이표는 정책명세 부록 [제안]. '
          '상태를 바꾸는 트랜잭션이 범용 상태 이력 `SYS_STATUS_HIST`에 1행을 쓴다 (대상 유형 2개는 시스템 SY-64 A, DC-212 A).'),
  ('STATUS_CHANGED_AT','배송 사고 상태 변경 일시','Delivery Accident Status Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '등록할 때와 상태가 바뀔 때만 고친다. 같은 상태로 며칠째인지 본다 (DC-211 A).'),
  cd('DETECTION_METHOD_CD','사고 발견 경로 코드','Accident Detected By Code'),
  ('DETECTED_AT','사고 발견 일시','Accident Detected At',TS,'N','','',''),
  ('ACCIDENT_CN','사고 내용','Accident Description','VARCHAR(334)','Y','','','개인정보를 적지 않는다.'),
 ]),
 ('택배사 접수와 담당', [
  ('COURIER_CASE_NO','택배사 사고 접수 번호','Courier Accident Case Number','VARCHAR(50)','Y','','',
   '택배사가 준 사고 번호. 배상 회신·청구서 상계 줄에서 이 사고를 찾는 열쇠라 일반 IX를 둔다. 형식·재사용을 몰라 UK는 걸지 않는다 [확인 필요: 택배사 계약]. '
   '접수 확인 일시와 함께 NULL이거나 함께 NOT NULL (CK, DC-207 A).'),
  ('COURIER_CASE_ACCEPTED_AT','택배사 사고 접수 확인 일시','Courier Accident Case Accepted At',TS,'Y','','',
   '택배사가 사고를 받았다고 확인한 시각. 우리가 통지한 시각 `COURIER_NOTIFIED_AT`과 다르다. 상태가 택배사 접수 확인 이후면 NOT NULL (CK, DC-207 A).'),
  ('RESPONSIBLE_ADMIN_USER_ID','배송 사고 담당 관리자 식별 번호','Delivery Accident Responsible Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`',
   'NULL이면 미배정. 넘길 때 덮어쓰고, 누가 언제 바꿨는지는 시스템 데이터 변경 로그 대상으로 남긴다 (시스템 SY-65 A, DC-209 A).'),
  ('NEXT_FOLLOWUP_AT','사고 다음 확인 예정 일시','Delivery Accident Next Follow-up At',TS,'Y','','',
   '택배사 회신·서류·배상을 기다릴 때 담당자가 정해 덮어쓴다. 종결이면 NULL (CK). 기한 감시 작업이 지난 일정을 알린다 (DC-208 A, DC-221 A).'),
 ]),
 ('택배사 기한', [
  ('COURIER_NOTICE_DEADLINE_DT','택배사 통지 기한 일자','Courier Notice Deadline Date','DATE','Y','','',
   '수령일 + 14일. 일부 멸실·훼손이면 NOT NULL (CK, 택배 표준약관 25조 1항).' + ('' if pickup else ' 지나면 택배사 책임이 소멸한다.')),
  ('COURIER_NOTIFIED_AT','택배사 통지 일시','Courier Notified At',TS,'Y','','',''),
  ('DEADLINE_BASE_DT','택배사 기한 기산 일자','Courier Deadline Base Date','DATE','Y','','',
   '책임 소멸일을 계산한 날짜. 받지 못한 연착은 비우고 화면에 "기한 미산정"으로 보인다. 박스가 도착하면 그 배송 완료 트랜잭션이 채우고, '
   '끝내 오지 않으면 유형을 전부 멸실로 바꾸고 인도 예정일로 채운다 (DC-213 A, 택배 표준약관 25조 2항).'),
  cd('DEADLINE_BASE_TYPE_CD','택배사 기한 기산 구분 코드','Courier Deadline Base Type Code','Y',
     desc='실제 수령일 / 인도 예정일. 유형이 전부 멸실이면 인도 예정일, 다른 유형이면 실제 수령일 (CK, DC-213 A).'),
  ('LIABILITY_EXPIRY_DT','택배사 책임 소멸 일자','Courier Liability Expiry Date','DATE','Y','','',
   '기산 일자 + 1년 (CK, 택배 표준약관 25조 2항).' + ('' if pickup else ' 사고증명서 발행 기한(19조)과 같다.')
   + ' 기산 일자·기산 구분과 함께 NULL이거나 함께 NOT NULL (CK, DC-213 A로 NULL 허용).'),
 ]),
 ('배상 청구', [
  amt('COMPENSATION_CLAIM_AMT','배상 청구액','Compensation Claim Amount',
      '택배 표준약관 22조.' + ('' if pickup else ' 신고 가액이 있으면 그 금액이 한도다.') + ' 청구 전에 적어 둘 수 있다.', null='Y', d=''),
  ('COMPENSATION_CLAIMED_AT','배상 청구 일시','Compensation Claimed At',TS,'Y','','',
   '택배사에 실제로 청구한 시각. 상태가 배상 청구·배상 결정이면 NOT NULL, 청구 일시가 있으면 청구액도 NOT NULL (CK, DC-215 A). 청구 전에 종결하면 NULL로 남는다.'),
  ('PROOF_SUBMITTED_AT','손해 입증 서류 제출 일시','Loss Proof Submitted At',TS,'Y','','','처음 낸 시각. 보완 제출로 바꾸지 않는다 (DC-214 B).'),
  ('COMPENSATION_DUE_DT','우선 배상 기한 일자','Priority Compensation Due Date','DATE','Y','','',
   '서류 제출일 + 30일 (택배 표준약관 22조 5항). 제출 일시가 있으면 NOT NULL (CK). 보완 요청으로 다시 세지 않는다 [확인 필요: 법무] (DC-214 B).'),
  ('SUPPLEMENT_REQUESTED_AT','택배사 서류 보완 요청 일시','Courier Supplement Requested At',TS,'Y','','',
   '보완이 여러 번이면 마지막 요청으로 덮어쓰고 지난 값은 데이터 변경 로그로 본다 (DC-214 B).'),
  ('SUPPLEMENT_DUE_DT','택배사 서류 보완 기한 일자','Courier Supplement Due Date','DATE','Y','','',
   '택배사가 정했을 때만. 있으면 보완 요청 일시 NOT NULL (CK, DC-214 B).'),
  ('SUPPLEMENT_SUBMITTED_AT','택배사 서류 보완 제출 일시','Courier Supplement Submitted At',TS,'Y','','',
   '보완 요청 일시 이후 (CK, NULL이면 통과). 요청 일시가 있고 이 칸이 비면 "보완 미제출" (DC-214 B).'),
 ]),
 ('배상 결정과 수령', [
  ('COMPENSATION_DECIDED_AT','택배사 배상 결정 일시','Courier Compensation Decided At',TS,'Y','','',
   '결정 코드·승인 배상액과 함께 NULL이거나 함께 NOT NULL. 상태가 배상 결정이면 NOT NULL (CK, DC-216 A). '
   '이의 제기로 다시 결정되면 세 칸을 덮어쓰고 지난 값은 데이터 변경 로그로 본다 (시스템 SY-65 A).'),
  cd('COMPENSATION_DECISION_CD','택배사 배상 결정 코드','Courier Compensation Decision Code','Y',
     desc='전액 승인 / 일부 승인 / 전액 거절. 택배사가 알린 사실이라 금액에서 계산하지 않고 저장한다 (DC-216 A).'),
  amt('COMPENSATION_APPROVED_AMT','택배사 승인 배상액','Courier Approved Compensation Amount',
      '전액 승인이면 청구액과 같고, 일부 승인이면 0보다 크고 청구액보다 작고, 전액 거절이면 0 (CK, DC-216 A). 결정 전에는 NULL.', null='Y', d=''),
  ('COMPENSATION_REJECTION_REASON_CN','배상 거절 사유','Compensation Reject Reason','VARCHAR(167)','Y','','','결정 코드가 전액 거절이면 NOT NULL (CK, DC-216 A로 상태 조건을 옮김).'),
  cd('EXPECTED_COMPENSATION_METHOD_CD','택배사 배상 예정 방식 코드','Expected Courier Compensation Method Code','Y',
     desc='계좌 입금 / 운임 상계 / 혼합. 택배사 회신 때 채운다. 정산이 입금과 청구서 상계 중 무엇을 기다릴지 안다 (DC-217 A).'),
  amt('COMPENSATION_RECEIVED_AMT','배상 받은 금액 (확인 누계)','Compensation Received Amount (Confirmed Total)',
      '실제로 받은 것을 확인한 누계(입금 + 운임 상계). 2·3차에는 사고 담당 관리자가 입금·청구서를 보고 누계를 직접 넣고(나눠 받으면 덮어씀) 지난 값은 데이터 변경 로그로 본다 (차수-16 A). '
      '4차부터는 정산 대사 트랜잭션이 이 행을 잠근 뒤 맞춰진 줄의 합계를 다시 계산해 덮어쓰고, 건별 내역은 정산(청구서 행·계좌 거래·조정 원장, 4차)에만 둔다 '
      '(DC-217 A, 정산 WC-33 A·WC-64 A). 4차를 열 때 이미 종결된 사고는 그대로 둔다. 승인 배상액 이하이고, 승인 배상액이 NULL이면 NULL (CK). 미수령 = 승인 배상액 − 이 값.', null='Y', d=''),
  ('COMPENSATION_RECEIVED_AT','배상 받은 금액 갱신 일시','Compensation Received Updated At',TS,'Y','','','받은 금액을 마지막으로 고친 시각(2·3차 담당 관리자, 4차부터 정산, 차수-16 A). 받은 금액과 함께 채운다 (CK).'),
 ]),
 ('종결', [
  ('ACCIDENT_CLOSED_AT','배송 사고 종결 일시','Delivery Accident Closed At',TS,'Y','','',
   '종결 사유와 함께 상태가 종결이면 NOT NULL, 아니면 NULL (CK, DC-218 A). 종결하면 다음 확인 예정 일시를 비운다.'),
  cd('ACCIDENT_CLOSE_REASON_CD','배송 사고 종결 사유 코드','Delivery Accident Close Reason Code','Y',n=30,
     desc='배상 대사 완료(받은 금액 = 승인 배상액), 거절 수용(결정 코드 전액 거절), 청구 철회, 손해 없음, 책임 기간 경과, 중복 접수 (CK, DC-218 A).'),
 ]),
 ('고객 쪽 연결', [
  fk('SOURCE_INQUIRY_ID','원인 고객 문의 ID','Source Customer Inquiry Identifier','CLM_INQUIRY','Y','',
     '고객 신고로 등록한 사고면 그 1:1 문의. 고객이 올린 사진은 문의 첨부 `CLM_INQUIRY_ATTACHMENT`를 증빙으로 쓴다 (고객센터 CL-71 A). '
     '택배사 통지·회수 검수로 발견하면 NULL. 문의를 파기하면 NULL로 바꾼다 (주문 OC-354 A와 같음). 부모가 3차라 FK 제약은 3차 (DC-220 B, 차수-8 A). '
     '고객 보상 클레임은 이 행을 가리키는 클레임의 보상 원인 ' + who + '운송장 사고 ID로 찾는다 (사고 1 : 클레임 N, 클레임 CL-31 A, DC-219 A로 사고 쪽 `CLAIM_ID`를 지움).'),
 ]),
 ('동시 갱신', [rowver()]),
    ]

_ACC_CHECK = [
 '유형이 일부 멸실·훼손이면 `COURIER_NOTICE_DEADLINE_DT` NOT NULL. 다른 유형이면 제약 없음 (NULL이면 통과)',
 '`COURIER_CASE_NO`와 `COURIER_CASE_ACCEPTED_AT`은 둘 다 NULL이거나 둘 다 NOT NULL. 상태가 `COURIER_ACCEPTED`·`COMPENSATION_CLAIMED`·`COMPENSATION_DECIDED`이면 둘 다 NOT NULL (DC-207 A)',
 '상태가 `CLOSED`이면 `NEXT_FOLLOWUP_AT` IS NULL (DC-208 A)',
 '`DEADLINE_BASE_DT`, `DEADLINE_BASE_TYPE_CD`, `LIABILITY_EXPIRY_DT`는 셋 다 NULL이거나 셋 다 NOT NULL. NOT NULL이면 `LIABILITY_EXPIRY_DT = DEADLINE_BASE_DT + INTERVAL 1 YEAR` (DC-213 A)',
 '`DEADLINE_BASE_TYPE_CD`가 NOT NULL이면 유형 `TOTAL_LOSS` ⇔ `EXPECTED_DELIVERY`, 다른 유형 ⇔ `ACTUAL_RECEIPT` (NULL이면 통과, DC-213 A)',
 '`PROOF_SUBMITTED_AT`이 NOT NULL이면 `COMPENSATION_DUE_DT` NOT NULL',
 '`SUPPLEMENT_DUE_DT` 또는 `SUPPLEMENT_SUBMITTED_AT`이 NOT NULL이면 `SUPPLEMENT_REQUESTED_AT` NOT NULL. `SUPPLEMENT_SUBMITTED_AT >= SUPPLEMENT_REQUESTED_AT` (둘 중 하나가 NULL이면 통과, DC-214 B)',
 '`COMPENSATION_CLAIMED_AT`이 NOT NULL이면 `COMPENSATION_CLAIM_AMT` NOT NULL. 상태가 `COMPENSATION_CLAIMED`·`COMPENSATION_DECIDED`이면 `COMPENSATION_CLAIMED_AT` NOT NULL (DC-215 A)',
 '`COMPENSATION_DECIDED_AT`, `COMPENSATION_DECISION_CD`, `COMPENSATION_APPROVED_AMT`는 셋 다 NULL이거나 셋 다 NOT NULL. 상태가 `COMPENSATION_DECIDED`이면 셋 다 NOT NULL (DC-216 A)',
 '결정 코드 `APPROVED_FULL`이면 승인액 = 청구액, `APPROVED_PARTIAL`이면 0 < 승인액 < 청구액, `REJECTED`이면 승인액 = 0이고 `COMPENSATION_REJECTION_REASON_CN` NOT NULL (결정 코드가 NULL이면 통과, 청구액이 NULL인데 결정 코드가 전액·일부 승인이면 막힘, DC-216 A)',
 '`COMPENSATION_RECEIVED_AMT`와 `COMPENSATION_RECEIVED_AT`은 둘 다 NULL이거나 둘 다 NOT NULL. `COMPENSATION_RECEIVED_AMT`가 NOT NULL이면 `COMPENSATION_APPROVED_AMT` IS NOT NULL AND `COMPENSATION_RECEIVED_AMT <= COMPENSATION_APPROVED_AMT` (DC-217 A)',
 '상태가 `CLOSED`이면 `ACCIDENT_CLOSED_AT`과 `ACCIDENT_CLOSE_REASON_CD` NOT NULL, 아니면 둘 다 NULL. 종결 사유 `SETTLEMENT_CONFIRMED`이면 받은 금액 = 승인 배상액(둘 다 NOT NULL), `REJECTION_ACCEPTED`이면 결정 코드 `REJECTED` (DC-218 A)',
]
_ACC_IX = '(`ACCIDENT_STATUS_CD`, `COURIER_NOTICE_DEADLINE_DT`) (통지 기한 감시), `COURIER_CASE_NO` (택배사 번호로 찾기, DC-207 A), `NEXT_FOLLOWUP_AT` (오늘 볼 사고, DC-208 A), `RESPONSIBLE_ADMIN_USER_ID` (FK, DC-209 A), `SOURCE_INQUIRY_ID` (FK, 부모 3차, DC-220 B)'

table(t='DLV_WAYBILL_ACCIDENT', ko='배송 사고 (출고 운송장의 택배사 배상 청구)', en='Delivery Accident per Waybill',
 desc='출고 박스 1개에 생긴 사고 1건 (운송장 1 : 사고 N). 택배사와의 배상 청구 과정(통지, 접수 확인, 청구, 결정, 수령, 종결)을 담는다. 고객 보상과 상품 단위 처리는 클레임이 맡는다 (T-3 A, DC-15 A, 세부 1-29). 배상 상계는 정산. 회수 박스 사고는 회수 배송 사고 `DLV_PICKUP_WAYBILL_ACCIDENT` (DC-89 B). 2026-12-12 DC-207~DC-222로 보강.',
 basis='T-3 A, DC-15 A, DC-63 A, DC-89 B, DC-105 A, DC-207~DC-222, 택배 표준약관 18·19·22·25조',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 운송장과 함께 지운다. 재발송 요청이 가리키면 그 요청을 먼저 지운다. 범용 상태 이력의 이 사고 행도 함께 지운다 (DC-212 A)',
 cols=[
 ('식별', [
  ('WAYBILL_ACCIDENT_ID','배송 사고 고유 식별 번호','Delivery Accident Unique Identifier',ID,'N','','PK',''),
  fk('SHIPMENT_WAYBILL_ID','사고 운송장 식별 번호','Accident Waybill Identifier','DLV_SHIPMENT_WAYBILL'),
 ]),
 ] + _acc_groups(False),
 idx=['IX `SHIPMENT_WAYBILL_ID` (FK), ' + _ACC_IX],
 check=_ACC_CHECK)

# =========================================================== 8. 상태 이력
table(t='DLV_SHIPMENT_STATUS_HIST', ko='출고 요청·출고 상태 이력', en='Shipment Request and Shipment Status History',
 desc=('출고 요청과 출고의 상태 전이, 보류 적용·해제, 출발 전 취소 요청·철회, 정정마다 1행 (DC-140 A). 운송장 상태는 추적 이벤트가 이력이라 여기 두지 않는다 (T-1 C). '
       '회수 요청·회수 접수의 이력은 회수 상태 이력 `DLV_PICKUP_STATUS_HIST`에 둔다 (DC-90 A). 누가 바꿨는지는 시스템 컬럼 `CREATED_BY_TYPE_CD`·`CREATED_BY`에 남는다 '
       '(택배사는 `EXTERNAL` + 업체 코드, 선행 8). 이력은 대상 행을 고치는 UPDATE와 같은 트랜잭션에서 쓰고, 그 UPDATE가 올린 행 버전을 남긴다 (DC-141 A). '
       '`CHANGED_AT`은 실제 업무 시각, `CREATED_AT`은 DB 기록 시각이다 (DC-144 A).'),
 basis='T-1 C, T-4 A, DC-28 A, DC-90 A, DC-140 A~DC-146 A, 선행 6, 선행 8',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=('삭제하지 않음 (이력). 대상 행을 지우는 배치가 먼저 이 행들을 지운다. 출고·운송장·출고 요청 상품·배송 사고를 지우기 전에 그 행을 원인으로 가리키는 '
         '이력 행(원인 FK, DC-143 A)도 먼저 지운다'),
 part='없음 (DC-99 B, DC-28 A 변경). 대상 행을 지우는 배치가 먼저 이 행들을 행 단위로 지우므로 파티션 이득이 없고, '
       'MySQL 파티션 테이블은 FK를 걸 수 없어 FK를 지키려고 파티션을 두지 않는다 (MY-7 A 예외, 회원 C-235 B와 같음)',
 keep='대상 출고 요청·출고와 같다 (DC-28 A)',
 cols=[
 ('식별', [
  ('SHIPMENT_STATUS_HIST_ID','출고 상태 이력 ID','Status History Unique Identifier',ID,'N','','PK',''),
 ]),
 ('대상', [
  fk('SHIPMENT_REQUEST_ID','대상 출고 요청 ID','Target Shipment Request Identifier','DLV_SHIPMENT_REQUEST','Y','UK1','대상 둘 중 정확히 하나 (CK, 선행 6).'),
  fk('SHIPMENT_ID','대상 출고 ID','Target Shipment Identifier','DLV_SHIPMENT','Y','UK2'),
  ('AFTER_TARGET_ROW_VER','변경 후 대상 행 버전','Target Row Version After Change','BIGINT','N','','UK1, UK2, CK (>= 0)',
   ('이 이력과 같은 트랜잭션에서 대상 출고 요청 또는 출고의 `ROW_VER`를 올린 직후 값. 최초 생성 행은 0. (대상, 이 값) UK 2개로 같은 변경의 이력이 두 번 생기지 않는다 '
    '(대상 컬럼이 NULL인 행은 MySQL UK 검사에서 빠진다). 다시 온 통지는 조건부 UPDATE가 0행이라 이력을 쓰지 않는다. 반영 순서는 이 값으로 본다 (DC-141 A, 주문 `AFTER_ORDER_ITEM_ROW_VER`와 같음).')),
 ]),
 ('변경', [
  cd('HISTORY_EVENT_TYPE_CD','이력 사건 유형 코드','History Event Type Code',n=30,
     desc='최초 생성, 상태 전이, 보류 적용·해제(요청 대상만), 출발 전 취소 요청·철회(출고 대상만), 정정 (DC-140 A). 전·후 상태와의 관계는 CK.'),
  ('BEFORE_STATUS_CD','변경 전 상태 코드','Before Status Code','VARCHAR(30)','Y','','CK (테이블 수준)','최초 생성이면 NULL. 대상이 요청이면 출고 요청 상태, 출고이면 출고 상태의 값이다.'),
  ('AFTER_STATUS_CD','변경 후 상태 코드','After Status Code','VARCHAR(30)','N','','CK (테이블 수준)','보류·출발 전 취소 요청 사건과 시각만 고친 정정은 전 상태와 같다.'),
  cd('STATUS_CHANGE_REASON_CD','상태 변경 사유 코드','Status Change Reason Code',n=30,
     desc='이 행이 생긴 이유 (DC-140 A). 기타·관리자 처리이면 `STATUS_CHANGE_REASON_CN` 필수 (애플리케이션 검사).'),
  ('CHANGED_AT','상태 변경 일시','Status Changed At (Business Time)',TS,'N','CURRENT_TIMESTAMP(6)','',
   '실제로 일이 일어난 시각. 늦게 입력하거나 정정한 행도 업무 시각을 넣고, 기록 시각은 `CREATED_AT`이다 (DC-144 A, DC-135 A와 같음).'),
  ('STATUS_CHANGE_REASON_CN','상태 변경 사유 메모','Status Change Reason','VARCHAR(167)','Y','','','관리자가 바꾸면 필수 (애플리케이션 검사).'),
 ]),
 ('보류', [
  cd('SHIPMENT_HOLD_REASON_CD','출고 보류 사유 코드','Shipment Hold Reason Code','Y',n=30,desc='보류 적용 행에서만 NOT NULL (CK, T-4 A, DC-142 A). 이 행이 보류 1건이다.'),
  fk('RELEASED_SHIPMENT_STATUS_HIST_ID','해제 대상 보류 적용 이력 ID','Released Hold Status History Identifier','DLV_SHIPMENT_STATUS_HIST','Y','UK3',
     '보류 해제 행이 가리키는 같은 요청의 보류 적용 행 (자기 참조). UK로 한 보류를 두 번 풀지 못한다. 같은 요청의 보류 적용 행인지는 애플리케이션이 검사한다 (DC-142 A).'),
  cd('HOLD_RELEASE_REASON_CD','보류 해제 사유 코드','Hold Release Reason Code','Y',n=30,
     desc='보류 해제 행에서만 NOT NULL (CK). 값은 주문 보류 해제 사유와 같다 (주문 OC-124 C). 해제한 관리자는 이 행의 `CREATED_BY`다 (DC-142 A).'),
  ('AFTER_ACTIVE_HOLD_CNT','변경 후 진행 중 보류 건수','Active Hold Count After Change','INT','Y','','CK (>= 0)',
   '보류 적용·해제 행에서만 NOT NULL (CK). 출고 요청 `ACTIVE_HOLD_CNT`를 같은 트랜잭션에서 고친 뒤의 값 (DC-142 A).'),
 ]),
 ('원인', [
  fk('SOURCE_SHIPMENT_ID','원인 출고 ID','Causing Shipment Identifier','DLV_SHIPMENT','Y','',
     '요청 대상 행에서 그 요청을 바꾼 출고 (예: 합포장 출고 1건 출발로 요청 여러 건이 출고 완료). 출고 대상 행이면 NULL (CK, DC-143 A).'),
  fk('SOURCE_SHIPMENT_WAYBILL_ID','원인 출고 운송장 ID','Causing Waybill Identifier','DLV_SHIPMENT_WAYBILL','Y','',
     '판정의 계기가 된 운송장 (예: 혼합 종결을 만든 마지막 반송 박스, 원래 박스 인도 확인 보류의 원래 운송장) (DC-143 A).'),
  ref('SOURCE_TRACKING_EVENT_ID','원인 추적 이벤트 ID','Causing Tracking Event Identifier',
      desc=('값 참조. 추적 이벤트는 파티션 테이블이라 FK를 걸 수 없고(MY-7) 발생한 달의 말일부터 12개월이 지나면 지워진다(DC-191 A). ID가 PK 첫 컬럼이라 발생 일시 없이 찾는다. '
            'NOT NULL이면 `SOURCE_SHIPMENT_WAYBILL_ID` NOT NULL (CK, DC-143 A).')),
  fk('SOURCE_SHIPMENT_REQUEST_ITEM_ID','원인 출고 요청 상품 ID','Causing Shipment Request Item Identifier','DLV_SHIPMENT_REQUEST_ITEM','Y','',
     '요청 전체의 전이를 일으킨 상품 줄 (예: 마지막 줄의 전량 결품으로 요청 취소) (DC-143 A).'),
  ('OUT_OF_STOCK_PROCESS_KEY_VAL','원인 결품 처리 키','Causing Out-of-Stock Process Key','VARCHAR(100)','Y','','',
   '결품으로 바뀐 행. 재고 해제·결제 환불 요청·주문 상태 이력과 같은 키 (`DLV_PICK:`, `WMS_COUNT:`, `PLAN_CANCEL:`, `INSPECT_SHORT:`, DC-107 A, DC-169 A). NOT NULL이면 `SOURCE_SHIPMENT_REQUEST_ITEM_ID` NOT NULL (CK, DC-143 A).'),
  fk('SOURCE_WAYBILL_ACCIDENT_ID','원인 배송 사고 ID','Causing Waybill Accident Identifier','DLV_WAYBILL_ACCIDENT','Y','',
     '사고 조사 결과로 바뀐 행 (예: 분실 확정에 따른 출고 종결). 배송 사고는 2차라 FK도 2차 (DC-143 A).'),
  ref('SOURCE_ORDER_RECORD_ID','원인 주문 처리 기록 ID','Causing Order Record Identifier',
      desc='값 참조 (다른 도메인, 5-1 B). 주문 배송지 변경 등 주문 처리 기록 `ORD_ORDER_RECORD`(2차) 때문에 보류·재구성된 행. 주소 값은 복사하지 않는다 (DC-143 A).'),
  ref('SOURCE_BATCH_RUN_ID','원인 배치 실행 ID','Causing Batch Run Identifier',
      desc='배치 실행 이력 `SYS_BATCH_RUN.BATCH_RUN_ID` 값 참조, FK 없음 (배치 BT-21 A, DC-197 A). 배치가 바꾼 행 (예: 출고 가능일 도래로 출고 대기). 주문 상품 상태 이력과 같다 (DC-143 A).'),
 ]),
 ('정정', [
  fk('CORRECTED_SHIPMENT_STATUS_HIST_ID','정정 대상 출고 상태 이력 ID','Corrected Status History Identifier','DLV_SHIPMENT_STATUS_HIST','Y','',
     ('정정 행이 가리키는 원래 이력 행 (자기 참조, `ON DELETE` 없음 MY-9). 원래 행은 고치지 않는다. 같은 대상의 행인지는 애플리케이션이 검사한다. '
      '예: 17:20 출발로 확정했으나 17:45에 떠난 출고는 출고 → 출고, `CHANGED_AT` 17:45인 정정 행이 17:20 행을 가리킨다 (DC-144 A, DC-119 A).')),
  cd('STATUS_CORRECTION_TYPE_CD','정정 유형 코드','Status Correction Type Code','Y',n=30,
     desc='정정 행에서만 NOT NULL (CK). 출고 확정 무효는 출고 상태 전이라 정정 유형이 아니다 (DC-144 A).'),
 ]),
 ('판정 수량', [
  ('AFTER_REQUEST_SHIPPED_QTY','변경 후 요청 출고 수량 합계','Request Shipped Quantity After Change','INT','Y','','CK (>= 0)',
   '요청 대상 최초 생성·상태 전이·정정 행에서 요청 상품 `SHIPPED_QTY` 합계를 복사하고 NOT NULL (CK, DC-146 A, DC-151 A). 출고 대상 행과 보류·출발 전 취소 행이면 NULL (CK).'),
  ('AFTER_REQUEST_REMAINING_SHIP_QTY','변경 후 요청 남은 출고 수량 합계','Request Remaining Quantity After Change','INT','Y','','CK (>= 0)',
   '요청 상품 `REMAINING_SHIP_QTY`(DC-113 B) 합계 (DC-146 A). 출고 대상 행이면 NULL (CK).'),
  ('AFTER_VALID_WAYBILL_CNT','변경 후 유효 운송장 수','Valid Waybill Count at Judgment','INT','Y','','CK (>= 0)',
   '출고 대상 최초 생성·상태 전이·정정 행에서 출고의 운송장 결과 수 4개(DC-117 A)를 복사하고 NOT NULL (CK, DC-151 A). 나중에 다시 계산돼도 그때의 판정이 남는다 (DC-146 A). 요청 대상 행과 보류·출발 전 취소 행이면 NULL (CK).'),
  ('AFTER_DELIVERED_WAYBILL_CNT','변경 후 배송 완료 운송장 수','Delivered Waybill Count at Judgment','INT','Y','','CK (>= 0)',''),
  ('AFTER_COURIER_RETURNED_WAYBILL_CNT','변경 후 반송 완료 운송장 수','Returned Waybill Count at Judgment','INT','Y','','CK (>= 0)',''),
  ('AFTER_LOST_WAYBILL_CNT','변경 후 분실 운송장 수','Lost Waybill Count at Judgment','INT','Y','','CK (>= 0)',''),
 ]),
 ],
 idx=['UK1 (`SHIPMENT_REQUEST_ID`, `AFTER_TARGET_ROW_VER`), UK2 (`SHIPMENT_ID`, `AFTER_TARGET_ROW_VER`) (DC-141 A), UK3 `RELEASED_SHIPMENT_STATUS_HIST_ID` (DC-142 A)',
      'IX (`SHIPMENT_REQUEST_ID`, `CHANGED_AT`), (`SHIPMENT_ID`, `CHANGED_AT`) (FK)',
      'IX `SOURCE_SHIPMENT_ID`, `SOURCE_SHIPMENT_WAYBILL_ID`, `SOURCE_SHIPMENT_REQUEST_ITEM_ID`, `SOURCE_WAYBILL_ACCIDENT_ID`, `CORRECTED_SHIPMENT_STATUS_HIST_ID` (FK), `SOURCE_TRACKING_EVENT_ID`, `SOURCE_ORDER_RECORD_ID`, `SOURCE_BATCH_RUN_ID` (값 참조) (DC-143 A, DC-144 A)'],
 check=['`SHIPMENT_REQUEST_ID`와 `SHIPMENT_ID` 중 정확히 하나만 NOT NULL (선행 6)',
        '전·후 상태 값: 요청 대상이면 출고 요청 상태 값, 출고 대상이면 출고 상태 값 (`BEFORE_STATUS_CD`가 NULL이면 통과)',
        ('사건 유형 (DC-140 A): 최초 생성 ⇔ `BEFORE_STATUS_CD` NULL. 상태 전이이면 전 상태 NOT NULL이고 전 ≠ 후. 보류 적용·해제, 출발 전 취소 요청·철회이면 전 = 후 (NULL이면 막음). '
         '보류 사건은 `SHIPMENT_REQUEST_ID` NOT NULL, 출발 전 취소 사건은 `SHIPMENT_ID` NOT NULL'),
        ('보류 (DC-142 A): 보류 적용 ⇔ `SHIPMENT_HOLD_REASON_CD` NOT NULL. 보류 해제 ⇔ `RELEASED_SHIPMENT_STATUS_HIST_ID`, `HOLD_RELEASE_REASON_CD` 둘 다 NOT NULL. '
         '보류 적용·해제 ⇔ `AFTER_ACTIVE_HOLD_CNT` NOT NULL'),
        '정정 (DC-144 A): 정정 ⇔ `CORRECTED_SHIPMENT_STATUS_HIST_ID`, `STATUS_CORRECTION_TYPE_CD` 둘 다 NOT NULL',
        ('원인 (DC-143 A): 출고 대상이면 `SOURCE_SHIPMENT_ID` NULL. `SOURCE_TRACKING_EVENT_ID`가 NOT NULL이면 `SOURCE_SHIPMENT_WAYBILL_ID` NOT NULL. '
         '`OUT_OF_STOCK_PROCESS_KEY_VAL`이 NOT NULL이면 `SOURCE_SHIPMENT_REQUEST_ITEM_ID` NOT NULL'),
        ('판정 수량 (DC-146 A, DC-151 A): 사건 유형이 최초 생성·상태 전이·정정이면 요청 대상은 요청 수량 2개 NOT NULL·운송장 수 4개 NULL, 출고 대상은 운송장 수 4개 NOT NULL·요청 수량 2개 NULL. '
         '보류 적용·해제, 출발 전 취소 요청·철회이면 6개 모두 NULL. 배송 완료 + 반송 완료 + 분실 <= 유효 (NULL이면 통과)')])

# =========================================================== 회수 (DC-84 재확인 B~DC-95 A, 2026-12-03, 모두 2차)
# 2-1 B(출고·회수를 같은 테이블에 구분 코드로)를 DC-84 재확인 B로 바꿔 회수를 따로 둔다. 출고 쪽과 같은 모양 5단계(DC-85 A)에
# 회수 추적 이벤트·회수 배송 사고(DC-89 B)와 회수 상태 이력(DC-90 A)을 더한 8개. 모두 2차 (DC-86 A). 이름은 `DLV_PICKUP_*` (DC-87 A).
# 회수에 적용한 기존 결정은 FK 대상만 바꿔 옮겼다: 재접수 DC-22 A(새 회수 접수·새 회수 운송장), 회수 완료 DC-58 A, 반환받은 날 DC-21 A, 지정 택배 방문 회수 DC-35 B.
PICKUP_KEEP = ('행: 이 요청이 만든 회수 접수가 모두 지워진 뒤 지운다. 접수 없이 취소된 요청은 취소 일시 `CANCELED_AT` + 5년이 지나면 일 배치가 지운다 '
               '(출고 요청과 같음, DC-173 A)')

table(t='DLV_PICKUP_REQUEST', ko='회수 요청 (고객에게서 창고로 가져올 것)', en='Pickup Request',
 desc='고객에게서 창고로 가져와야 할 것 1건. 클레임이 반품·교환·수선 회수를 접수할 때 만든다. 출고 요청에서 회수를 떼어 냈다 (DC-84 재확인 B, 2-1 B 변경). '
      '교환 재발송 출고 요청은 `PRECEDING_PICKUP_REQUEST_ID`로 이 행을 가리켜 회수 완료를 기다린다 (DC-92 A). 주문·클레임 ID는 FK 없이 값으로 가리킨다 (5-1 B). 개인정보는 없다.',
 basis='2-1 B(DC-84로 변경), 5-1 B, DC-21 A, DC-22 A, DC-25 A, DC-31 A, DC-35 B, DC-36 A, DC-39 B, DC-49 A, DC-54 A, DC-58 A, DC-66 A, DC-84 재확인 B, DC-85 A, DC-86 A, DC-87 A, DC-91 A, DC-93 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep=PICKUP_KEEP,
 cols=[
 ('식별', [
  ('PICKUP_REQUEST_ID','회수 요청 고유 식별 번호','Pickup Request Unique Identifier',ID,'N','','PK',
   '업무 번호는 두지 않는다. 고객센터는 주문번호·클레임 번호·송장번호로 부른다 (출고 요청과 같음, DC-1 B).'),
  cd('PICKUP_REASON_CD','회수 요청 원인 코드','Pickup Request Reason Code',n=30,
     desc='반품 회수, 교환 회수, 수선 회수. 출고 요청 원인 코드에 있던 회수 값 3개를 옮겼다 (DC-91 A). 원인별 내부 목표 영업일 수는 `ATTR1` 정책값 (DC-54 A).'),
  ('PICKUP_REQUEST_KEY_VAL','회수 요청 생성 중복 방지 키','Pickup Request Creation Idempotency Key Value','VARCHAR(100)','N','','UK',
   '클레임 접수가 재시도돼도 같은 요청이 두 번 생기지 않게 한다 (DC-31 A와 같은 방식). 형식은 `CLAIM:{클레임 ID}:PICKUP`이고 클레임당 회수 요청 1건이다. 재접수는 회수 접수 새 행이라 회수 요청은 그대로다 (DC-22 A, DC-193 A). 같은 키로 다시 오면 기존 요청을 돌려준다.'),
  ref('ORDER_ID','원래 주문 식별 번호','Original Order Identifier','N',
      '회수 대상 상품을 판 주문. 매일 검증 배치가 주문에 없는 값을 찾는다 (5-1 B).'),
  ref('CLAIM_ID','회수 클레임 식별 번호','Pickup Claim Identifier','N',
      '반품·교환·수선 클레임 `CLM_CLAIM`(이름 후보). 클레임당 회수 요청 1건 (DC-193 A). 값 참조, FK 없음 (클레임 CL-39 A, DC-194 A).'),
 ]),
 ('상태', [
  cd('PICKUP_REQUEST_STATUS_CD','회수 요청 상태 코드','Pickup Request Status Code',n=30,
     desc='출고 요청 상태 코드에 있던 회수 값 4개와 취소를 옮겼다 (DC-91 A, DC-58 A). 바뀔 때마다 회수 상태 이력에 남긴다 (DC-90 A).'),
  ('REQUESTED_AT','회수 요청 일시','Pickup Requested At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
  ('STATUS_CHANGED_AT','회수 요청 상태 변경 일시 (마지막)','Pickup Request Status Changed At',TS,'N','CURRENT_TIMESTAMP(6)','',
   '상태 코드와 같은 UPDATE에서 갱신한다. 정체 감시용 (출고 요청과 같은 방식, DC-49 A).'),
  ('PICKUP_COMPLETED_AT','회수 완료 일시 (마지막 박스 창고 도착)','Pickup Completed At (Last Box Arrived)',TS,'Y','','',
   '마지막 회수 운송장의 `DELIVERED_AT`(반환받은 날, DC-21 A). 상태가 회수 완료이면 NOT NULL, 그 밖에는 NULL (CK) (DC-58 A). 반품 환급 기한(전자상거래법 18조 2항)의 기산점이다.'),
  ('INTERNAL_PICKUP_TARGET_DT','내부 목표 회수 접수 일자','Internal Pickup Booking Target Date','DATE','N','','',
   '요청일 + 원인별 N영업일(`PICKUP_REASON_CD` `ATTR1` 정책값). 만들 때 계산해 저장하고 고치지 않는다 (DC-54 A와 같은 방식). 넘기면 예외 수동 처리(내부 목표 초과). 처음 값은 반품·교환·수선 모두 1영업일이다. 회사 안의 목표라 고객 약속이나 법정 기한으로 쓰지 않는다 (DC-272 A).'),
 ]),
 ('도착 창고', [
  fk('WAREHOUSE_ID','도착 창고 식별 번호','Destination Warehouse Identifier','SCM_WAREHOUSE','N','',
     '반품 입고를 맡는 출고 센터 1곳 (DC-66 A, 재고 IC-351 B). 고객 출고 가능 창고인지는 애플리케이션이 검사한다.'),
 ]),
 ('회수 재접수', [
  ('PICKUP_RETRY_CNT','회수 재접수 횟수','Pickup Retry Count','INT','N','0','CK (>= 0)',
   '회수 실패 뒤 택배사에 다시 접수한 횟수. 재접수마다 새 회수 접수·회수 운송장(새 송장)을 만든다. 정책값 `DELIVERY_POLICY.PICKUP_RETRY_MAX` 한도를 넘으면 예외 수동 처리로 올린다 (DC-22 A). '
   '출고 요청에서 옮겼다 (DC-93 A). 이름은 DC-36 A.'),
  cd('LAST_PICKUP_FAILURE_REASON_CD','마지막 회수 실패 사유 코드','Last Pickup Failure Reason Code','Y',n=30,
     desc='상태가 회수 실패이면 NOT NULL (CK) (DC-22 A, DC-58 A). 재접수해 회수 접수 완료로 돌아가도 값은 남긴다. 출고 요청에서 옮겼다 (DC-93 A).'),
 ]),
 ('취소', [
  ('CANCELED_AT','회수 요청 취소 일시','Pickup Request Canceled At',TS,'Y','','','상태가 취소이면 NOT NULL (CK).'),
  cd('PICKUP_REQUEST_CANCEL_REASON_CD','회수 요청 취소 사유 코드','Pickup Request Cancel Reason Code','Y',n=30,desc='상태가 취소이면 NOT NULL (CK).'),
 ]),
 ('예외 수동 처리', [
  cd('PICKUP_MANUAL_CHECK_REASON_CD','회수 요청 예외 수동 처리 사유 코드','Pickup Request Exception Manual Handling Reason Code','Y',n=30,
     desc='출고 요청과 같은 방식 (DC-25 A). 회수 재접수 한도 초과는 출고 요청 사유에서 옮겼다 (DC-93 A). 정렬은 `ATTR2` 그룹 순.'),
  ('MANUAL_CHECK_FLAGGED_AT','예외 수동 처리 대상 표시 일시','Exception Manual Handling Flagged At',TS,'Y','','','사유 코드와 함께 채운다 (CK).'),
  ('MANUAL_CHECK_RESOLVED_AT','예외 수동 처리 완료 일시','Exception Manual Handling Resolved At',TS,'Y','','','NULL이면 미처리 (표시 일시가 있을 때).'),
 ]),
 ('동시 갱신', [rowver()]),
 ],
 idx=['UK `PICKUP_REQUEST_KEY_VAL` (생성 중복 방지)',
      'IX `ORDER_ID`, `CLAIM_ID` (FK 없는 값 참조, 5-1 B), `WAREHOUSE_ID` (FK)',
      'IX (`PICKUP_REQUEST_STATUS_CD`, `INTERNAL_PICKUP_TARGET_DT`) (목표 초과 감시), (`PICKUP_REQUEST_STATUS_CD`, `STATUS_CHANGED_AT`) (정체 감시)',
      'IX `IX_DLV_PICKUP_REQUEST_MANUAL_CHECK_OPEN` (함수 인덱스, 출고 요청과 같은 식)'],
 check=['`PICKUP_COMPLETED_AT`: 상태가 회수 완료이면 NOT NULL이고 >= `REQUESTED_AT`, 다른 상태이면 NULL (DC-58 A)',
        '상태가 회수 실패이면 `LAST_PICKUP_FAILURE_REASON_CD` NOT NULL (DC-22 A)',
        '상태가 취소이면 `CANCELED_AT`, 취소 사유 NOT NULL. 다른 상태이면 둘 다 NULL',
        '예외 수동 처리: 출고 요청과 같은 규칙'])

table(t='DLV_PICKUP_REQUEST_ITEM', ko='회수 요청 상품 (요청 안의 회수 대상과 수량)', en='Pickup Request Item',
 desc='회수 요청 1건 안의 클레임 상품 1개. 반품 때 돌려받는 사은품도 클레임이 사은품 반환 행을 클레임 상품으로 만들어 이 행이 가리킨다 (DC-46 A). 출고 요청 상품에서 회수 행을 떼어 냈다 (DC-84 재확인 B).',
 basis='DC-5 A, DC-46 A, DC-84 재확인 B, DC-85 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 회수 요청과 함께 지운다',
 cols=[
 ('식별', [
  ('PICKUP_REQUEST_ITEM_ID','회수 요청 상품 고유 식별 번호','Pickup Request Item Unique Identifier',ID,'N','','PK',''),
  fk('PICKUP_REQUEST_ID','회수 요청 식별 번호','Pickup Request Identifier','DLV_PICKUP_REQUEST'),
 ]),
 ('대상', [
  ref('CLAIM_ITEM_ID','대상 클레임 상품 식별 번호','Target Claim Item Identifier','N',
      '원래 주문 상품은 클레임이 가리킨다. 클레임 상품이 부모 요청의 클레임에 속하는지는 애플리케이션이 검사한다 (FK 없는 값 참조, 5-1 B). 클레임 상품 `CLM_CLAIM_ITEM`(이름 후보) 값 참조, FK 없음 (클레임 CL-39 A, DC-194 A).'),
 ]),
 ('실물', [
  fk('SKU_ID','실물 SKU 식별 번호','Physical SKU Identifier','PRD_SKU','Y','','판매 상품. 실물 둘 중 정확히 하나 (CK).'),
  fk('FREEBIE_ITEM_ID','실물 사은품 식별 번호','Physical Free Gift Item Identifier','SCM_FREEBIE_ITEM','Y','',
     '돌려받는 사은품 (DC-46 A). 창고의 사은품 품목 마스터(2차, WC-101~WC-128)를 가리킨다. 출고 요청 상품과 같은 방식이다 (DC-202 A, DC-204 A, DC-90 A).'),
 ]),
 ('수량', [
  qty('REQUEST_QTY','회수 요청 수량','Pickup Requested Quantity',d='',ck='CK (>= 1)'),
  qty('BOOKED_QTY','회수 접수 수량','Pickup Booked Quantity',
      '송장 취소도 회수 실패도 아닌 회수 운송장의 회수 운송장 상품 `BOOKED_QTY` 합계의 캐시. 회수 운송장이 회수 실패가 되는 트랜잭션(추적 이벤트 반영)에서 그 운송장 수량만큼 줄이고, 재접수 트랜잭션은 새 운송장 수량만 더한다. 송장 취소도 그 트랜잭션에서 줄인다. 매일 검증 배치도 같은 기준으로 센다 (DC-22 A, DC-154 A, DC-157 A).'),
  qty('CANCELED_QTY','취소 수량','Canceled Quantity','회수 접수 전 클레임 철회·변경으로 빠진 수량.'),
 ]),
 ],
 idx=['IX `PICKUP_REQUEST_ID`, `SKU_ID` (FK), `CLAIM_ITEM_ID` (값 참조)', 'IX `IX_DLV_PICKUP_REQUEST_ITEM_FREEBIE_ITEM_ID` (`FREEBIE_ITEM_ID`) (FK, DC-204 A)'],
 check=['실물 2개(`SKU_ID`, `FREEBIE_ITEM_ID`) 중 정확히 하나만 NOT NULL',
        '`BOOKED_QTY + CANCELED_QTY <= REQUEST_QTY`'])

table(t='DLV_PICKUP', ko='회수 접수 (택배사에 접수한 회수 단위)', en='Pickup',
 desc='택배사에 회수를 접수한 단위 1건. 고객 쪽 주소(보내는 곳)와 일시를 한 번만 둔다 (출고 1-1 B와 같은 모양, DC-85 A). 재접수마다 새 행을 만든다 (DC-22 A). '
      '보내는 사람·주소·서비스 유형이 같은 회수 요청 N건을 한 번에 접수할 수 있다 (합포장, DC-24 B). 요청과의 관계는 회수 운송장 상품 → 회수 요청 상품으로 이어진다. 지정 택배 방문 회수만 (DC-35 B).',
 basis='1-1 B, DC-6 A, DC-21 A, DC-22 A, DC-24 B, DC-27 B, DC-28 A, DC-35 B, DC-66 A, DC-84 재확인 B, DC-85 A, DC-91 A, 주문 OC-107 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, pii=True,
 keep=('개인정보: 원래 주문의 보유 사유·기산일·파기 예정일을 복사해 주문과 같은 날 NULL로 바꾼다 (출고와 같음, DC-27 B). 회수 요청 사항은 주문 규칙(5-8 B)과 같은 시점에 먼저 지운다. '
       '행: 파기 예정일이 지난 뒤 개인정보를 지우고 같은 배치에서 행을 지운다 (DC-28 A)'),
 cols=[
 ('식별', [
  ('PICKUP_ID','회수 접수 고유 식별 번호','Pickup Unique Identifier',ID,'N','','PK',''),
 ]),
 ('상태·일시', [
  cd('PICKUP_STATUS_CD','회수 접수 상태 코드 (회수 운송장 상태 요약)','Pickup Status Code (Pickup Waybill Status Summary)',n=30,
     desc='회수 운송장 상태로부터 정한다. 출고 상태 코드에 있던 회수 값(회수 접수, 회수 실패)과 배송 중·배송 완료를 옮겼다 (DC-91 A). 바뀔 때마다 회수 상태 이력에 남긴다 (DC-90 A).'),
  ('PICKUP_BOOKED_AT','회수 접수 일시','Pickup Booked At',TS,'N','CURRENT_TIMESTAMP(6)','','택배사에 회수를 접수한 시각. 출고에서 옮겼다.'),
  ('DELIVERED_AT','창고 도착 일시 (마지막 운송장)','Arrived at Warehouse At (Last Waybill)',TS,'Y','','',
   '이 접수의 모든 유효 회수 운송장이 창고에 도착한 때. 상태가 배송 완료이면 NOT NULL (CK). 반환받은 날은 회수 운송장 `DELIVERED_AT`이다 (DC-21 A).'),
 ]),
 ('고객 쪽 주소', [
  ('SENDER_NM','보내는 사람 이름','Sender Name','VARCHAR(50)','Y','','',
   '평문 + 저장 암호화 (회원 C-72). 클레임에서 복사한 회수지다 (출고 `RECIPIENT_NM`과 같은 방식, DC-6 A). 필수 여부는 애플리케이션이 검증한다 (파기 대상, 선행 7).'),
  ('SENDER_MOBILE_PHONE_NUMBER_ENC','보내는 사람 휴대폰 번호 암호문','Sender Mobile Phone Number Ciphertext','VARBINARY(49)','Y','','','AES-256-GCM (선행 5).'),
  ('POSTAL_CODE_VAL','회수지 우편번호','Pickup Postal Code','VARCHAR(5)','Y','','CK (숫자 5자리)','NULL이면 통과 (파기 뒤).'),
  ('ROAD_ADDR','회수지 도로명 주소','Pickup Road Name Address','VARCHAR(100)','Y','','','평문 + 저장 암호화 (회원 C-72).'),
  ('LOT_NUMBER_ADDR','회수지 지번 주소','Pickup Lot Number Address','VARCHAR(100)','Y','','',''),
  ('DETAIL_ADDRESS_ENC','회수지 상세 주소 암호문','Pickup Detail Address Ciphertext','VARBINARY(229)','Y','','','평문 최대 200바이트.'),
  cd('PICKUP_PLACE_CD','회수 장소 코드','Pickup Place Code','Y',desc='상품을 내놓는 곳. 회원 수령 장소 코드 그룹(`DELIVERY_PLACE`)을 함께 쓴다. 값을 더하면 출고 `DELIVERY_PLACE_CD`와 값 목록 CK를 함께 고친다.'),
  ('PICKUP_REQUEST_ENC','회수 요청 사항 암호문','Pickup Request Note Ciphertext','VARBINARY(329)','Y','','','택배 기사에게 전할 말. 평문 최대 300바이트 (출고 배송 요청 사항과 같음, DC-27 B).'),
 ]),
 ('도서산간', [
  cd('REMOTE_AREA_CD','도서산간 구분 코드 (접수 때 판단)','Remote Area Type Code (Judged at Booking)',desc='회수 할증 운임을 고르는 조건. 주문 코드 그룹을 함께 쓴다.'),
  fk('REMOTE_AREA_POSTCODE_ID','판단 근거 도서산간 기준표 식별 번호','Remote Area Postcode Basis Identifier','DLV_REMOTE_AREA_POSTCODE','Y','',
     '구분이 해당 없음이면 NULL, 제주·도서산간이면 NOT NULL (CK).'),
 ]),
 ('도착 창고', [
  fk('WAREHOUSE_ID','도착 창고 식별 번호','Destination Warehouse Identifier','SCM_WAREHOUSE','N','','묶인 회수 요청과 같다 (DC-66 A).'),
 ]),
 ('동시 갱신', [rowver()]),
 ],
 idx=['IX `REMOTE_AREA_POSTCODE_ID`, `WAREHOUSE_ID` (FK), (`PICKUP_STATUS_CD`, `PICKUP_BOOKED_AT`)',
      'IX `PII_RETENTION_END_DT` (파기 배치, 선행 7)'],
 check=['상태가 배송 완료이면 `DELIVERED_AT` NOT NULL',
        '`REMOTE_AREA_CD = NONE`이면 `REMOTE_AREA_POSTCODE_ID` NULL, 다른 값이면 NOT NULL'])

table(t='DLV_PICKUP_WAYBILL', ko='회수 운송장 (회수 박스 1개에 붙인 송장 1장)', en='Pickup Waybill',
 desc='회수 접수 안의 박스 1개에 붙은 회수 송장 1장. 택배사 회수 추적 이벤트가 상태를 바꾼다. 송장을 다시 받으면 새 행을 만든다 (DC-8 A와 같은 방식). '
      '창고 도착 일시가 반환받은 날이고(DC-21 A), 근거와 핵심 일시를 복사해 두어 추적 이벤트를 지운 뒤에도 남는다 (DC-9 A 방식). '
      'ID 채번(`AUTO_INCREMENT`)은 출고 운송장과 따로다. 재고 원장처럼 운송장 ID 하나로 두 테이블을 가리키는 값 참조는 원장 사유로 어느 테이블인지 가린다 (DC-94 B, 재고 넘김).',
 basis='3-9 C, DC-8 A, DC-9 A, DC-11 A, DC-17 A, DC-21 A, DC-70 A, DC-84 재확인 B, DC-85 A, DC-87 A, DC-88 A, DC-94 B, 선행 1, 선행 13, 택배 표준약관 20조',
 pk='대리 PK `AUTO_INCREMENT` (출고 운송장과 따로, DC-94 B)', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 회수 접수와 함께 지운다. 사고 행이 있으면 사고를 먼저 지운다',
 cols=[
 ('식별', [
  ('PICKUP_WAYBILL_ID','회수 운송장 고유 식별 번호','Pickup Waybill Unique Identifier',ID,'N','','PK',''),
  fk('PICKUP_ID','회수 접수 식별 번호','Pickup Identifier','DLV_PICKUP'),
  ('TRACKING_NO','회수 운송장 번호 (송장번호)','Pickup Waybill Tracking Number','VARCHAR(30)','N','','UK',
   '단독 UK (선행 13). 회수 접수 때 택배사 API로 받는다. 출고 운송장 `DLV_SHIPMENT_WAYBILL.TRACKING_NO`와의 중복은 출고 운송장과 같은 송장번호 이름 잠금을 같은 규칙(트랜잭션 전 잠금, 결과 1일 때만, 잠금 읽기)으로 잡고 두 테이블을 조회해 막고, 매일 검증 배치가 다시 본다 (DC-88 A, DC-153 A, DC-158 A). '
   '택배사 웹훅은 송장번호로 두 테이블을 찾는다.'),
  fk('EXTERNAL_VENDOR_ID','택배사 외부 업체 식별 번호','Courier External Vendor Identifier',VENDOR,'N','','외부 업체 마스터 (선행 13).'),
 ]),
 ('상태', [
  cd('PICKUP_WAYBILL_STATUS_CD','회수 운송장 상태 코드','Pickup Waybill Status Code',n=30,
     desc='회수 추적 이벤트가 바꾼다. 이력은 회수 추적 이벤트다 (T-1 C와 같은 방식, DC-89 B).'),
  ('STATUS_EVENT_OCCURRED_AT','현재 상태 근거 이벤트 발생 일시','Current Status Event Occurred At',TS,'Y','','','늦게 온 이벤트는 상태를 바꾸지 않는다 (DC-13 A와 같은 방식).'),
  fk('REISSUED_FROM_PICKUP_WAYBILL_ID','재발번 전 회수 운송장 식별 번호','Reissued From Pickup Waybill Identifier','DLV_PICKUP_WAYBILL','Y','UK',
     '송장을 다시 받으면 새 행이 이전 행을 가리키고 이전 행은 송장 취소가 된다. 이전 행 하나에 새 행은 하나 (UK).'
      ' 자기 행을 가리키지 않는지는 애플리케이션이 재발번할 때 검사하고 매일 검증 배치가 확인한다. MySQL CHECK는 `AUTO_INCREMENT` 컬럼(자기 ID)을 쓸 수 없어 CHECK를 두지 않는다 (DC-130 A, 주문 OC-253 A·상품 PC-118 A와 같음).'),
 ]),
 ('창고 도착', [
  ('DELIVERED_AT','창고 도착 일시 (반환받은 날)','Arrived at Warehouse At (Return Received)',TS,'Y','','',
   '반품 환급 3영업일(전자상거래법 18조 2항)의 기산점 (DC-21 A). 상태가 배송 완료이면 NOT NULL (CK). 2차에는 창고 고객 반품 입고 작업 `SCM_RECEIPT`의 도착 확인 트랜잭션이 같은 시각으로 채운다. 택배사 추적 이벤트 도착은 참고이고 매일 검증이 대조한다 (DC-228 A, 창고 WC-146 A).'),
  ('DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL','창고 도착 근거 이벤트 택배사 코드','Arrival Evidence Courier Event Code','VARCHAR(30)','Y','','','근거 이벤트의 택배사 원래 코드를 복사한다 (DC-9 A 방식).'),
  ('MANUAL_DELIVERY_BASIS_CN','수기 창고 도착 확인 근거','Manual Arrival Confirmation Basis','VARCHAR(167)','Y','','',
   '관리자가 도착을 직접 넣을 때 무엇을 보고 확인했는지. 수기 입력 3개는 모두 NULL이거나 모두 NOT NULL (CK) (DC-70 A와 같은 방식).'),
  ('MANUAL_DELIVERY_INPUT_AT','수기 창고 도착 입력 일시','Manual Arrival Input At',TS,'Y','','',''),
  ('MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID','수기 창고 도착 입력 관리자 식별 번호','Manual Arrival Input Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`','`SYS_ADMIN_USER.ADMIN_USER_ID` FK (DC-196 A).'),
 ]),
 ('일시', [
  ('WAYBILL_ISSUED_AT','송장 발번 일시','Tracking Number Issued At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
  ('PICKED_UP_AT','집화 일시 (기사 방문 수거)','Picked Up At',TS,'Y','','','택배사 책임이 시작되는 때 (택배 표준약관 20조).'),
 ]),
 ('상자', [
  cd('BOX_SIZE_CD','박스 규격 코드','Box Size Code',desc='상품 코드 그룹을 함께 쓴다 (상품 34 B). 운임표 조회 조건이다.'),
  ('WEIGHT_GRAM_VAL','실측 무게 (그램)','Measured Weight (Grams)','INT','Y','','CK (> 0)','창고 도착 때 잰다. NULL이면 통과.'),
 ]),
 ('운임', [
  fk('COURIER_RATE_ID','적용 택배사 운임표 식별 번호','Applied Courier Rate Identifier','DLV_COURIER_RATE','Y','',
     '박스 규격·지역·서비스 유형과 출고·회수 구분 = 회수(`PICKUP`)로 고른 행 (DC-11 A, DC-17 A, DC-91 A).'),
  amt('BASE_FREIGHT_AMT','기본 운임 (택배사에 내는 금액)','Base Freight Amount (Payable to Courier)','운임표에서 복사한다.', null='Y', d=''),
  amt('SURCHARGE_FREIGHT_AMT','할증 운임 (제주·도서산간)','Surcharge Freight Amount (Remote Area)','운임표에서 복사한다.', null='Y', d=''),
  cd('FREIGHT_BEARER_CD','운임 부담 주체 코드','Freight Bearer Code','Y',
     desc='반품 운임을 누가 내는지 (전자상거래법 18조 9·10항). 고객에게 받은 반품 배송비 금액은 클레임에 둔다 (DC-11 A). 출고 운송장과 같은 값 목록.'),
 ]),
 ('예외 수동 처리', [
  cd('PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD','회수 운송장 예외 수동 처리 사유 코드','Pickup Waybill Exception Manual Handling Reason Code','Y',n=40,
     desc='출고 운송장과 같은 방식 (DC-25 A). 도착 보장 위반은 회수에 없다.'),
  ('MANUAL_CHECK_FLAGGED_AT','예외 수동 처리 대상 표시 일시','Exception Manual Handling Flagged At',TS,'Y','','','사유 코드와 함께 채운다 (CK).'),
  ('MANUAL_CHECK_RESOLVED_AT','예외 수동 처리 완료 일시','Exception Manual Handling Resolved At',TS,'Y','','','NULL이면 미처리 (표시 일시가 있을 때).'),
 ]),
 ('동시 갱신', [rowver()]),
 ],
 idx=['IX `PICKUP_ID`, `EXTERNAL_VENDOR_ID`, `COURIER_RATE_ID` (FK)', 'IX `MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID` (FK → `SYS_ADMIN_USER`, DC-196 A)',
      'IX (`PICKUP_WAYBILL_STATUS_CD`, `STATUS_EVENT_OCCURRED_AT`) (추적 멈춤 감지)',
      'IX `IX_DLV_PICKUP_WAYBILL_MANUAL_CHECK_OPEN` (함수 인덱스, 출고 요청과 같은 식)'],
 check=['상태가 배송 완료이면 `DELIVERED_AT` NOT NULL. `DELIVERED_AT`이 NULL이면 근거 코드도 NULL',
        '`MANUAL_DELIVERY_BASIS_CN`, `MANUAL_DELIVERY_INPUT_AT`, `MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID`는 모두 NULL이거나 모두 NOT NULL이고, NOT NULL이면 `DELIVERED_AT` NOT NULL',
        '`COURIER_RATE_ID`, `BASE_FREIGHT_AMT`, `SURCHARGE_FREIGHT_AMT`, `FREIGHT_BEARER_CD`는 모두 NULL이거나 모두 NOT NULL',
        '예외 수동 처리: 출고 요청과 같은 규칙'])

table(t='DLV_PICKUP_WAYBILL_ITEM', ko='회수 운송장 상품 (어느 회수 박스에 무엇을 몇 개)', en='Pickup Waybill Item',
 desc='회수 박스 1개로 가져올 회수 요청 상품과 수량. 키는 출고 운송장 상품처럼 복합 PK다 (DC-15 A, DC-85 A). '
      '창고에 도착한 뒤 실제 수량·상태 검수는 클레임·재고(반품 검수)가 맡고, 배송은 물건이 움직인 사실만 둔다 (2-1 반영 문구).',
 basis='DC-15 A, DC-22 A, DC-24 B, DC-84 재확인 B, DC-85 A, 선행 1',
 pk='복합 PK (`PICKUP_WAYBILL_ID`, `PICKUP_REQUEST_ITEM_ID`), `AUTO_INCREMENT` 없음', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 회수 운송장과 함께 지운다',
 cols=[
 ('식별', [
  fk('PICKUP_WAYBILL_ID','회수 운송장 식별 번호','Pickup Waybill Identifier','DLV_PICKUP_WAYBILL','N','PK1'),
  fk('PICKUP_REQUEST_ITEM_ID','회수 요청 상품 식별 번호','Pickup Request Item Identifier','DLV_PICKUP_REQUEST_ITEM','N','PK2','한 박스에 같은 요청 상품은 한 행이다.'),
 ]),
 ('수량', [
  qty('BOOKED_QTY','회수 접수 수량','Pickup Booked Quantity',
      '이 박스로 가져오기로 택배사에 접수한 수량. 회수 요청 상품 `BOOKED_QTY`는 송장 취소도 회수 실패도 아닌 운송장의 이 값 합계다 (DC-154 A). 접수 뒤에는 고치지 않아 실패한 운송장에도 원래 접수 수량이 남는다.',d='',ck='CK (>= 1)'),
 ]),
 ],
 idx=['IX `PICKUP_REQUEST_ITEM_ID` (FK, PK 두 번째 컬럼)'])

table(t='DLV_PICKUP_TRACKING_EVENT', ko='회수 추적 이벤트 (회수 운송장 상태 이력)', en='Pickup Tracking Event',
 desc='회수 운송장에 대해 택배사가 보낸 추적 이벤트 1건, 또는 관리자 정정·시스템 이벤트 1건. 출고 추적 이벤트와 같은 모양으로 따로 둔다 (DC-89 B). 출고 추적 이벤트에 더한 수신·중복·판정·정정 컬럼을 같게 두고, 실패는 회수 실패 사유·방문 차수·재방문 일자로 둔다. 수령 방법·인도 증빙은 창고 도착이라 두지 않는다 (DC-139 A). 웹훅 처리는 송장번호로 출고·회수 운송장을 찾아 맞는 테이블에 쓴다.',
 basis='T-1 C, T-2 B, DC-13 A, DC-14 B, DC-16 A, DC-20 B, DC-89 B, DC-139 A',
 pk='복합 PK (`PICKUP_TRACKING_EVENT_ID` `AUTO_INCREMENT`, `EVENT_OCCURRED_AT`): MySQL은 파티션 키가 PK에 들어가야 한다 (DC-102 A, 회원 C-236 A)', cache='-',
 delete='삭제하지 않음 (로그). 파티션 단위로 제거 (선행 4)',
 part=('월 단위 `RANGE COLUMNS` 파티션 (이벤트 발생 일시 `EVENT_OCCURRED_AT`, DC-100 A로 수신 일시에서 바꿈, DC-14 B, DC-28 A). '
        'Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고 기록한 달(추적 이벤트는 발생한 달)의 말일부터 12개월이 지난 파티션을 지우며(파티션 달 말일 + 12개월 < 오늘, DC-191 A, 배치 BT-30 A), 끝에 `MAXVALUE` 안전 파티션을 둔다 (DC-102 A, 회원 C-237 A)'),
 keep='이벤트가 발생한 달의 말일부터 12개월 (DC-14 B와 같음, DC-100 A, 기산 DC-191 A). 공급·반환 기록은 회수 운송장의 일시·근거 컬럼으로 남는다',
 cols=[
 ('식별', [
  ('PICKUP_TRACKING_EVENT_ID','회수 추적 이벤트 고유 식별 번호','Pickup Tracking Event Unique Identifier',ID,'N','','PK1','`AUTO_INCREMENT`.'),
  ('PICKUP_WAYBILL_ID','회수 운송장 식별 번호','Pickup Waybill Identifier',ID,'N','','UK1, IX (FK 없음)','파티션 테이블이라 FK를 걸 수 없다 (MY-7 A, DC-100 A). 애플리케이션이 넣기 전에 회수 운송장를 확인하고, 매일 검증 배치가 없는 회수 운송장를 가리키는 행을 찾는다.'),
  ('EVENT_DEDUP_KEY_VAL','추적 이벤트 중복 방지 키','Tracking Event Deduplication Key','VARCHAR(128)','N','','UK2',
   '같은 이벤트를 한 번만 저장하는 키 (DC-133 A, DC-13 A·DC-101 A를 바꿈). 택배사 이벤트는 택배사 이벤트 식별값이 있으면 그 값, 없으면 "택배사 코드|초 단위로 맞춘 발생 일시|위치 코드|순번"으로 만든다. 수신 경로는 넣지 않아 웹훅과 주기 조회로 받은 같은 이벤트가 같은 키다. '
   '관리자 정정은 화면 제출 요청 키(다시 눌러도 같음), 시스템 이벤트는 "이벤트 종류|운송장"이다.'),
 ]),
 ('이벤트', [
  cd('EVENT_SOURCE_CD','이벤트 출처 코드','Event Source Code',desc='출고 추적 이벤트와 같은 값 목록.'),
  ('COURIER_EVENT_CD','택배사 이벤트 원래 코드','Courier Raw Event Code','VARCHAR(30)','Y','','',
   '택배사가 보낸 값 그대로. 출처가 택배사이면 NOT NULL (CK). 대응은 출고와 같은 공통코드 그룹 (T-2 B).'),
  cd('PICKUP_WAYBILL_STATUS_CD','대응 회수 운송장 상태 코드','Mapped Pickup Waybill Status Code','Y',n=30,
     desc='대응이 없으면 NULL로 저장하고 회수 운송장 예외 수동 처리(택배사 코드 대응 없음)로 올린다 (DC-20 B). 관리자 정정 행은 정정 뒤 회수 운송장 상태(이벤트 무효면 다시 판정한 상태)다 (DC-136 A).'),
  yn('STATUS_APPLIED_YN','회수 운송장 상태 반영 여부','Applied to Pickup Waybill Status Flag','N',
     '반영 판정이 반영일 때만 Y (CK, DC-134 A). 늦게 온 이벤트(발생 일시가 현재 상태 근거보다 앞섬)나 대응 없는 코드는 N (DC-13 A).'),
  ('EVENT_OCCURRED_AT','이벤트 발생 일시 (택배사 시각)','Event Occurred At (Courier Time)',TS,'N','','PK2, UK3',
   '파티션 키 (DC-100 A). 늦게 받은 옛 이벤트는 발생한 달 파티션에 들어간다. 관리자 정정 행은 정정한 실제 업무 시각(예: 11-21 10:00 배달)이고, 이벤트 무효 정정은 대상 이벤트의 발생 일시다. 입력 시각은 수신 일시와 `CREATED_AT`이다 (DC-135 A).'),
  ('RECEIVED_AT','이벤트 수신 일시','Event Received At',TS,'N','CURRENT_TIMESTAMP(6)','','처음 받은 시각. 다시 받으면 최근 중복 수신 일시에 남긴다 (DC-132 A).'),
  ('LOCATION_NM','이벤트 위치명 (영업소·터미널)','Event Location Name (Branch or Terminal)','VARCHAR(34)','Y','','',''),
  ('COURIER_LOCATION_CD','택배 영업소·터미널 코드','Courier Branch or Terminal Code','VARCHAR(40)','Y','','',
   '택배사가 주면 그대로. 이름이 같은 영업소를 가르고 이름이 바뀐 뒤에도 비교한다. 중복 방지 키에도 쓴다 (DC-138 A, DC-133 A).'),
 ]),
 ('상태 반영 판정', [
  cd('STATUS_DECISION_CD','회수 운송장 상태 반영 판정 코드','Pickup Waybill Status Decision Code',n=30,
     desc='반영 / 변경 없음 / 지난 이벤트 / 대응 없음 / 취소 송장 / 허용 안 되는 변경 / 순서 확인 필요. 운송장 상태 갱신과 같은 트랜잭션에서 쓴다. 공통코드에 대응을 더하면 대응 없음만 골라 다시 판정한다 (DC-134 A).'),
  ('STATUS_DECIDED_AT','회수 운송장 상태 판정 일시','Pickup Waybill Status Decided At',TS,'N','CURRENT_TIMESTAMP(6)','','다시 판정하면 마지막 판정 시각으로 고친다 (DC-134 A).'),
  cd('PREVIOUS_PICKUP_WAYBILL_STATUS_CD','판정 직전 회수 운송장 상태 코드','Previous Pickup Waybill Status Code',n=30,
     desc='판정할 때 회수 운송장의 상태. 예: 배송 완료인데 집화가 늦게 와 반영하지 않은 이유를 본다. 회수 운송장 상태 코드 값 목록을 함께 쓴다(값을 더하면 값 목록 CK를 함께 고친다) (DC-134 A).'),
  ('INVALIDATED_AT','이벤트 무효 처리 일시','Event Invalidated At',TS,'Y','','',
   '관리자 정정(이벤트 무효, 발생 시각 수정)이 이 이벤트를 무효로 한 시각. 같은 트랜잭션에서 채우고, 다시 판정할 때 이 이벤트를 근거에서 뺀다 (DC-136 A).'),
 ]),
 ('정정', [
  cd('CORRECTION_TARGET_TYPE_CD','정정 대상 구분 코드','Correction Target Type Code','Y',n=30,
     desc='보존 중인 이벤트 / 회수 운송장 기록. 1차 수기 배송 완료(DC-70 A)나 12개월이 지나 지운 이벤트처럼 가리킬 이벤트가 없으면 회수 운송장 기록이고, 무엇을 보고 고쳤는지는 정정 사유에 쓴다. 관리자 정정이면 NOT NULL (CK, DC-135 A).'),
  ('CORRECTED_EVENT_ID','정정 대상 회수 추적 이벤트 식별 번호','Corrected Pickup Tracking Event Identifier',ID,'Y','','IX (FK 없음)',
   '대상이 보존 이벤트이면 NOT NULL, 운송장 기록이면 NULL (CK, DC-135 A). 파티션 테이블이라 자기 참조 FK를 걸 수 없어 값으로만 둔다 (MY-7 A).'),
  ('CORRECTED_EVENT_OCCURRED_AT','정정 대상 이벤트 발생 일시','Corrected Event Occurred At',TS,'Y','','',
   '정정 대상 ID와 함께 NULL / NOT NULL. PK가 (ID, 발생 일시)라 대상을 그 달 파티션에서 바로 찾는다 (DC-135 A).'),
  cd('CORRECTION_ACTION_CD','정정 조치 코드','Correction Action Code','Y',n=30,
     desc='상태 변경 / 발생 시각 수정 / 이벤트 무효. 관리자 정정이면 NOT NULL. 이벤트 무효는 대상이 보존 이벤트일 때만 (CK). 이벤트 무효·발생 시각 수정은 원래 이벤트의 무효 처리 일시를 같은 트랜잭션에서 채운다 (DC-136 A).'),
  ('CORRECTION_REASON_CN','정정 사유','Correction Reason','VARCHAR(167)','Y','','','관리자 정정이면 NOT NULL (CK).'),
  ('CORRECTION_EVIDENCE_REF_VAL','정정 근거 문서 참조값','Correction Evidence Reference Value','VARCHAR(100)','Y','','',
   '택배사 확인서 번호 등 근거 문서를 찾는 값. 선택. 관리자 정정이 아니면 NULL (CK, DC-136 A).'),
 ]),
 ('회수 실패', [
  ('COURIER_FAILURE_REASON_CD','택배사 실패 사유 원래 코드','Courier Raw Failure Reason Code','VARCHAR(50)','Y','','','택배사가 실패 사유를 따로 주면 그대로 (DC-139 A, DC-137 A와 같음).'),
  cd('PICKUP_FAILURE_REASON_CD','회수 실패 사유 코드','Pickup Failure Reason Code','Y',n=30,
     desc='원래 사유를 공통코드 대응으로 바꾼 값. 회수 접수 `LAST_PICKUP_FAILURE_REASON_CD` 값 목록을 함께 쓰고(값을 더하면 값 목록 CK를 함께 고친다), 회수 접수의 마지막 회수 실패 사유는 이 값을 복사한다 (DC-139 A).'),
  ('PICKUP_ATTEMPT_NO','회수 방문 차수','Pickup Visit Attempt Number','INT','Y','','CK (>= 1)','택배사가 주면 그대로. NULL이면 통과 (DC-139 A).'),
  ('REVISIT_SCHEDULED_DT','재방문 예정 일자','Revisit Scheduled Date','DATE','Y','','','택배사가 재방문 날짜를 알리면 저장 (DC-139 A).'),
 ]),
 ('수신·중복', [
  cd('COURIER_INGEST_CHANNEL_CD','택배사 이벤트 최초 수신 경로 코드','Courier Event First Ingest Channel Code','Y',n=30,
     desc='웹훅 / 주기 조회. 출처가 택배사이면 NOT NULL, 아니면 NULL (CK). 첫 경로가 주기 조회인 이벤트 수가 웹훅이 놓친 수다 (DC-132 A, DC-20 B).'),
  ('COURIER_EVENT_ID_VAL','택배사 이벤트 식별값','Courier Event Identifier Value','VARCHAR(100)','Y','','IX',
   '택배사가 주면 그대로 [확인 필요: 택배사 API]. 같은 식별값인데 발생 일시가 다르게 오면 저장하지 않고 운송장 예외 수동 처리(택배사 대사 불일치)로 올린다 (DC-133 A).'),
  ('COURIER_EVENT_SEQUENCE_NO','택배사 이벤트 순번','Courier Event Sequence Number','BIGINT','Y','','','택배사가 송장 안 순서를 주면 그대로. 같은 시각 이벤트의 선후를 정하고 중복 방지 키에 쓴다 (DC-133 A).'),
  ('SOURCE_INTERFACE_LOG_ID','최초 수신 연동 로그 식별 번호','Source Courier Interface Log Identifier',ID,'Y','','',
   '이 이벤트가 처음 나온 웹훅 수신·추적 조회의 연동 로그 (`DLV_COURIER_INTERFACE_LOG`, 파티션 테이블이라 FK 없는 값). 출처가 택배사가 아니면 NULL (DC-132 A).'),
  ('SOURCE_INTERFACE_REQUESTED_AT','최초 수신 연동 로그 요청 일시','Source Courier Interface Log Requested At',TS,'Y','','','연동 로그 복합 PK의 두 번째 값. 로그 식별 번호와 함께 NULL / NOT NULL (CK, DC-132 A).'),
  ('DUPLICATE_RECEIVED_CNT','중복 수신 횟수','Duplicate Received Count','INT','N','0','CK (>= 0)',
   '같은 중복 방지 키로 다시 받은 횟수. 새 행 대신 이 값과 최근 중복 수신 일시를 고친다 (DC-132 A).'),
  ('LAST_DUPLICATE_RECEIVED_AT','최근 중복 수신 일시','Last Duplicate Received At',TS,'Y','','','중복 수신 횟수가 0이면 NULL, 1 이상이면 NOT NULL (CK, DC-132 A).'),
 ]),
 ],
 idx=['UK (`PICKUP_WAYBILL_ID`, `EVENT_DEDUP_KEY_VAL`, `EVENT_OCCURRED_AT`) (중복 수신 방지). 파티션 키 `EVENT_OCCURRED_AT`이 들어 있어 파티션 테이블에 걸 수 있다 (DC-133 A, DC-100 A, DC-13 A·DC-101 A의 함수 UK를 바꿈)',
      'IX (`PICKUP_WAYBILL_ID`, `COURIER_EVENT_ID_VAL`) (같은 식별값 시각 변경 감지, DC-133 A)', 'IX `CORRECTED_EVENT_ID`', 'IX (`STATUS_DECISION_CD`, `RECEIVED_AT`) (대응 없는 코드 다시 판정·감시, DC-134 A)'],
 check=['출처가 택배사이면 `COURIER_EVENT_CD`, `COURIER_INGEST_CHANNEL_CD` NOT NULL. 다른 출처이면 `COURIER_INGEST_CHANNEL_CD`, `SOURCE_INTERFACE_LOG_ID`, `SOURCE_INTERFACE_REQUESTED_AT` NULL (DC-132 A)',
        '`SOURCE_INTERFACE_LOG_ID`, `SOURCE_INTERFACE_REQUESTED_AT`는 둘 다 NULL이거나 둘 다 NOT NULL. `DUPLICATE_RECEIVED_CNT = 0`이면 `LAST_DUPLICATE_RECEIVED_AT` NULL, 1 이상이면 NOT NULL (DC-132 A)',
        '`STATUS_APPLIED_YN = Y`이면 `STATUS_DECISION_CD = APPLIED`이고 반대도 같다. `PICKUP_WAYBILL_STATUS_CD`가 NULL이면 `STATUS_APPLIED_YN = N`. 출처가 택배사이고 `PICKUP_WAYBILL_STATUS_CD`가 NULL이면 `STATUS_DECISION_CD = UNMAPPED_CODE`이고 반대도 같다 (DC-134 A)',
        '출처가 관리자 정정이면 `CORRECTION_TARGET_TYPE_CD`, `CORRECTION_ACTION_CD`, `CORRECTION_REASON_CN` NOT NULL. 다른 출처이면 정정 6개(대상 구분, 대상 ID, 대상 발생 일시, 조치, 사유, 근거 참조값) 모두 NULL (DC-135 A, DC-136 A)',
        '`CORRECTION_TARGET_TYPE_CD = STORED_EVENT`이면 `CORRECTED_EVENT_ID`, `CORRECTED_EVENT_OCCURRED_AT` NOT NULL, `WAYBILL_RECORD`이면 둘 다 NULL (NULL이면 통과). `CORRECTION_ACTION_CD = INVALIDATE_EVENT`이면 `CORRECTION_TARGET_TYPE_CD = STORED_EVENT` (DC-135 A, DC-136 A)',
        '`PICKUP_WAYBILL_STATUS_CD`가 NOT NULL이고 `PICKUP_FAILED`이 아니면 `COURIER_FAILURE_REASON_CD`, `PICKUP_FAILURE_REASON_CD`, `PICKUP_ATTEMPT_NO`, `REVISIT_SCHEDULED_DT` 모두 NULL (대응 상태가 NULL이면 통과, DC-139 A)'])

table(t='DLV_PICKUP_WAYBILL_ACCIDENT', ko='회수 배송 사고 (회수 운송장의 택배사 배상 청구)', en='Delivery Accident per Pickup Waybill',
 desc='회수 박스 1개에 생긴 사고 1건 (회수 운송장 1 : 사고 N). 출고 배송 사고와 같은 모양으로 따로 둔다 (DC-89 B, 2026-12-12 DC-222 A로 같은 보강). 고객 환급·보상은 클레임이 맡는다. 회수 사고는 재발송이 없어 출고 요청이 이 행을 가리키지 않는다.',
 basis='T-3 A, DC-15 A, DC-89 B, DC-207~DC-222, 택배 표준약관 18·19·22·25조',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=CORE_DEL, part=CORE_PART, keep='행: 부모 회수 운송장과 함께 지운다. 범용 상태 이력의 이 사고 행도 함께 지운다 (DC-212 A)',
 cols=[
 ('식별', [
  ('PICKUP_WAYBILL_ACCIDENT_ID','회수 배송 사고 고유 식별 번호','Pickup Delivery Accident Unique Identifier',ID,'N','','PK',''),
  fk('PICKUP_WAYBILL_ID','사고 회수 운송장 식별 번호','Accident Pickup Waybill Identifier','DLV_PICKUP_WAYBILL'),
 ]),
 ] + _acc_groups(True),
 idx=['IX `PICKUP_WAYBILL_ID` (FK), ' + _ACC_IX],
 check=_ACC_CHECK)

table(t='DLV_PICKUP_STATUS_HIST', ko='회수 요청·회수 접수 상태 이력', en='Pickup Request and Pickup Status History',
 desc=('회수 요청과 회수 접수의 상태 전이와 정정마다 1행. 출고 쪽 상태 이력(1차)을 고치지 않고 회수 쪽을 따로 둔다 (DC-90 A). 회수 운송장 상태는 회수 추적 이벤트가 이력이다. '
       '출고 쪽과 같은 모양이고 보류와 판정 수량 사본만 없다 (회수에 없는 개념, DC-147 A). `CHANGED_AT`은 실제 업무 시각, `CREATED_AT`은 DB 기록 시각이다.'),
 basis='T-1 C, DC-28 A, DC-90 A, DC-147 A, 선행 6, 선행 8',
 pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=('삭제하지 않음 (이력). 대상 행을 지우는 배치가 먼저 이 행들을 지운다. 회수 접수·회수 운송장·회수 배송 사고를 지우기 전에 그 행을 원인으로 가리키는 이력 행도 먼저 지운다'),
 part='없음 (DC-99 B, DC-28 A 변경). 대상 행을 지우는 배치가 먼저 이 행들을 행 단위로 지우므로 파티션 이득이 없고, '
       'MySQL 파티션 테이블은 FK를 걸 수 없어 FK를 지키려고 파티션을 두지 않는다 (MY-7 A 예외, 회원 C-235 B와 같음)',
 keep='대상 회수 요청·회수 접수와 같다',
 cols=[
 ('식별', [
  ('PICKUP_STATUS_HIST_ID','회수 상태 이력 고유 식별 번호','Pickup Status History Unique Identifier',ID,'N','','PK',''),
 ]),
 ('대상', [
  fk('PICKUP_REQUEST_ID','대상 회수 요청 식별 번호','Target Pickup Request Identifier','DLV_PICKUP_REQUEST','Y','UK1','대상 둘 중 정확히 하나 (CK, 선행 6).'),
  fk('PICKUP_ID','대상 회수 접수 식별 번호','Target Pickup Identifier','DLV_PICKUP','Y','UK2'),
  ('TARGET_ROW_VER','반영 직후 대상 행 버전','Target Row Version After Change','BIGINT','N','','UK1, UK2, CK (>= 0)',
   '대상 회수 요청 또는 회수 접수의 `ROW_VER`를 같은 트랜잭션에서 올린 직후 값. 최초 생성 행은 0 (DC-147 A, DC-141 A와 같음).'),
 ]),
 ('변경', [
  cd('HISTORY_EVENT_TYPE_CD','이력 사건 유형 코드','History Event Type Code',n=30,
     desc='출고 쪽 값 목록을 함께 쓰고 최초 생성, 상태 전이, 정정 3값만 허용한다 (CK, DC-147 A).'),
  ('BEFORE_STATUS_CD','바뀌기 전 상태 코드','Before Status Code','VARCHAR(30)','Y','','CK (테이블 수준)','최초 생성이면 NULL. 대상이 요청이면 회수 요청 상태, 접수이면 회수 접수 상태의 값이다.'),
  ('AFTER_STATUS_CD','바뀐 뒤 상태 코드','After Status Code','VARCHAR(30)','N','','CK (테이블 수준)','시각만 고친 정정은 전 상태와 같다.'),
  cd('PICKUP_STATUS_CHANGE_REASON_CD','회수 상태 처리 사유 코드','Pickup Status Change Reason Code',n=30,
     desc='이 행이 생긴 이유 (DC-147 A). 기타·관리자 처리이면 `CHANGE_REASON_CN` 필수 (애플리케이션 검사).'),
  ('CHANGED_AT','상태 변경 일시 (실제 업무 시각)','Status Changed At (Business Time)',TS,'N','CURRENT_TIMESTAMP(6)','',
   '실제로 일이 일어난 시각. 기록 시각은 `CREATED_AT`이다 (DC-147 A, DC-144 A와 같음).'),
  ('CHANGE_REASON_CN','상태 변경 사유','Status Change Reason','VARCHAR(167)','Y','','','관리자가 바꾸면 필수 (애플리케이션 검사).'),
 ]),
 ('원인', [
  fk('SOURCE_PICKUP_ID','원인 회수 접수 식별 번호','Causing Pickup Identifier','DLV_PICKUP','Y','',
     '요청 대상 행에서 그 요청을 바꾼 회수 접수 (예: 창고 도착으로 회수 완료). 접수 대상 행이면 NULL (CK, DC-147 A).'),
  fk('SOURCE_PICKUP_WAYBILL_ID','원인 회수 운송장 식별 번호','Causing Pickup Waybill Identifier','DLV_PICKUP_WAYBILL','Y','',''),
  ref('SOURCE_PICKUP_TRACKING_EVENT_ID','원인 회수 추적 이벤트 식별 번호','Causing Pickup Tracking Event Identifier',
      desc='값 참조 (파티션 테이블, MY-7). NOT NULL이면 `SOURCE_PICKUP_WAYBILL_ID` NOT NULL (CK, DC-147 A).'),
  fk('SOURCE_PICKUP_WAYBILL_ACCIDENT_ID','원인 회수 배송 사고 식별 번호','Causing Pickup Waybill Accident Identifier','DLV_PICKUP_WAYBILL_ACCIDENT','Y','',''),
  ref('BATCH_RUN_ID','원인 배치 실행 식별 번호','Causing Batch Run Identifier',desc='배치 실행 이력 `SYS_BATCH_RUN.BATCH_RUN_ID` 값 참조, FK 없음 (DC-147 A, 배치 BT-21 A, DC-197 A).'),
 ]),
 ('정정', [
  fk('CORRECTED_PICKUP_STATUS_HIST_ID','정정 대상 회수 상태 이력 식별 번호','Corrected Pickup Status History Identifier','DLV_PICKUP_STATUS_HIST','Y','',
     '정정 행이 가리키는 원래 이력 행 (자기 참조, `ON DELETE` 없음). 원래 행은 고치지 않는다 (DC-147 A).'),
  cd('STATUS_CORRECTION_TYPE_CD','정정 유형 코드','Status Correction Type Code','Y',n=30,desc='정정 행에서만 NOT NULL (CK). 출고 쪽과 같은 값 목록 (DC-147 A).'),
 ]),
 ],
 idx=['UK1 (`PICKUP_REQUEST_ID`, `TARGET_ROW_VER`), UK2 (`PICKUP_ID`, `TARGET_ROW_VER`) (DC-147 A)',
      'IX (`PICKUP_REQUEST_ID`, `CHANGED_AT`), (`PICKUP_ID`, `CHANGED_AT`) (FK)',
      'IX `SOURCE_PICKUP_ID`, `SOURCE_PICKUP_WAYBILL_ID`, `SOURCE_PICKUP_WAYBILL_ACCIDENT_ID`, `CORRECTED_PICKUP_STATUS_HIST_ID` (FK), `SOURCE_PICKUP_TRACKING_EVENT_ID`, `BATCH_RUN_ID` (값 참조)'],
 check=['`PICKUP_REQUEST_ID`와 `PICKUP_ID` 중 정확히 하나만 NOT NULL (선행 6)',
        '전·후 상태 값: 요청 대상이면 회수 요청 상태 값, 접수 대상이면 회수 접수 상태 값 (`BEFORE_STATUS_CD`가 NULL이면 통과)',
        ('사건 유형 (DC-147 A): 최초 생성·상태 전이·정정만. 최초 생성 ⇔ `BEFORE_STATUS_CD` NULL. 상태 전이이면 전 상태 NOT NULL이고 전 ≠ 후. '
         '정정 ⇔ `CORRECTED_PICKUP_STATUS_HIST_ID`, `STATUS_CORRECTION_TYPE_CD` 둘 다 NOT NULL'),
        ('원인: 접수 대상이면 `SOURCE_PICKUP_ID` NULL. `SOURCE_PICKUP_TRACKING_EVENT_ID`가 NOT NULL이면 `SOURCE_PICKUP_WAYBILL_ID` NOT NULL')])

# =========================================================== 9. 운임표
table(t='DLV_COURIER_RATE', ko='택배사 운임표 (택배사에 내는 계약 단가)', en='Courier Rate',
 desc='택배사 계약 운임 1개 조합(출고·회수 구분 × 서비스 유형 × 박스 규격 × 지역 구분)과 적용 기간 1행. 기본 운임과 할증 운임을 한 행에 둔다 (T-5 A, DC-17 A). 고객이 낸 배송비(주문 6-6 A)와는 별개다. 택배사 청구 대사는 정산이 이 단가로 한다.',
 basis='T-5 A, DC-11 A, DC-17 A, 선행 4, DC-32 C, DC-91 A',
 pk='대리 PK `AUTO_INCREMENT`', cache='-', ldel=True,
 delete='논리 삭제 (마스터, 선행 4). 운송장이 가리키면 지우지 않고 적용 종료일로 끝낸다', part='없음', keep='논리 삭제 뒤 1년 (선행 4). 운송장이 가리키는 행은 지우지 않는다',
 cols=[
 ('식별', [
  ('COURIER_RATE_ID','택배사 운임표 고유 식별 번호','Courier Rate Unique Identifier',ID,'N','','PK',''),
 ]),
 ('조건', [
  fk('EXTERNAL_VENDOR_ID','택배사 외부 업체 식별 번호','Courier External Vendor Identifier',VENDOR,'N','UK1'),
  cd('SHIP_PICKUP_TYPE_CD','출고·회수 구분 코드','Shipment / Pickup Type Code',ck='CK (값 목록), UK2',
     desc='출고 운송장은 `SHIP`, 회수 운송장은 `PICKUP` 행을 고른다. 출고·회수 테이블을 나눈 뒤 이 구분 컬럼은 운임표에만 남는다 (DC-91 A).'),
  cd('DELIVERY_SERVICE_TYPE_CD','배송 서비스 유형 코드','Delivery Service Type Code',ck='CK (값 목록), UK3'),
  cd('BOX_SIZE_CD','박스 규격 코드','Box Size Code',ck='CK (값 목록), UK4',desc='상품 코드 그룹을 함께 쓴다.'),
  cd('REMOTE_AREA_CD','지역 구분 코드','Remote Area Type Code',ck='CK (값 목록), UK5',desc='주문 코드 그룹을 함께 쓴다. 해당 없음 행에는 할증 운임이 0이다.'),
 ]),
 ('금액', [
  amt('BASE_FREIGHT_AMT','기본 운임','Base Freight Amount'),
  amt('SURCHARGE_FREIGHT_AMT','할증 운임 (제주·도서산간)','Surcharge Freight Amount (Remote Area)','지역 구분이 해당 없음이면 0 (CK).'),
 ]),
 ('적용 기간', [
  ('APPLY_START_DT','적용 시작 일자','Apply Start Date','DATE','N','','UK6',''),
  ('APPLY_END_DT','적용 종료 일자','Apply End Date','DATE','Y','','','NULL이면 계속 적용. 같은 조합의 기간 겹침은 애플리케이션이 검사한다.'),
 ]),
 ],
 idx=['UK (`EXTERNAL_VENDOR_ID`, `SHIP_PICKUP_TYPE_CD`, `DELIVERY_SERVICE_TYPE_CD`, `BOX_SIZE_CD`, `REMOTE_AREA_CD`, `APPLY_START_DT`)'],
 check=['`APPLY_END_DT >= APPLY_START_DT` (NULL이면 통과)', '`REMOTE_AREA_CD = NONE`이면 `SURCHARGE_FREIGHT_AMT = 0`'])

# =========================================================== 10. 도서산간 기준표
table(t='DLV_REMOTE_AREA_POSTCODE', ko='도서산간 우편번호 기준표', en='Remote Area Postcode',
 desc='제주·도서산간 우편번호 1개와 적용 기간 1행 (T-7 A). 없는 우편번호는 해당 없음이다. 주문(5-7 A)과 출고(OC-107 A)가 이 표로 판단한다. 고객에게 받는 추가 배송비 금액은 여기 두지 않고 구분 코드별로 공통코드 `ATTR`에 둔다 (DC-18 B).',
 basis='T-7 A, DC-18 B, 주문 5-7 A, 주문 OC-107 A, 회원 22-4',
 pk='대리 PK `AUTO_INCREMENT`', cache='-', ldel=True,
 delete='논리 삭제 (마스터, 선행 4). 출고가 가리키면 지우지 않고 적용 종료일로 끝낸다', part='없음', keep='논리 삭제 뒤 1년 (선행 4). 출고가 가리키는 행은 지우지 않는다',
 cols=[
 ('식별', [
  ('REMOTE_AREA_POSTCODE_ID','도서산간 기준표 고유 식별 번호','Remote Area Postcode Unique Identifier',ID,'N','','PK',''),
 ]),
 ('기준', [
  ('POSTAL_CODE_VAL','우편번호','Postal Code','VARCHAR(5)','N','','UK1, CK (숫자 5자리)',''),
  cd('REMOTE_AREA_CD','도서산간 구분 코드','Remote Area Type Code',desc='주문 코드 그룹을 함께 쓰되 해당 없음은 넣지 않는다 (CK).'),
 ]),
 ('적용 기간', [
  ('APPLY_START_DT','적용 시작 일자','Apply Start Date','DATE','N','','UK2',''),
  ('APPLY_END_DT','적용 종료 일자','Apply End Date','DATE','Y','','','NULL이면 계속 적용. 같은 우편번호의 기간 겹침은 애플리케이션이 검사한다.'),
 ]),
 ('근거', [
  ('BASIS_DESC','기준 근거 (택배사 기준표 버전 등)','Basis Description (Courier Table Version etc.)','VARCHAR(67)','Y','','',''),
 ]),
 ],
 idx=['UK (`POSTAL_CODE_VAL`, `APPLY_START_DT`)'],
 check=['`REMOTE_AREA_CD <> NONE`', '`APPLY_END_DT >= APPLY_START_DT` (NULL이면 통과)'])

# =========================================================== 11. 연동 로그
table(t='DLV_COURIER_INTERFACE_LOG', ko='택배사 연동 요약 로그', en='Courier Interface Summary Log',
 desc='택배사 API 호출 1회, 또는 추적 웹훅 수신 1회당 1행. 원문(수령인 이름·휴대폰·주소가 들어 있음)은 DB에 두지 않고 외부 로그 도구 추적 값으로 찾아간다 (DC-19 A, 결제 7-1 C와 같음). 출고 요청·운송장 ID는 FK 없이 둔다. '
      '출고와 회수 호출을 한 테이블에 시간순으로 둔다 (DC-95 A).',
 basis='DC-19 A, DC-20 B, DC-95 A, 선행 6, 결제 7-1 C',
 pk='복합 PK (`COURIER_INTERFACE_LOG_ID` `AUTO_INCREMENT`, `REQUESTED_AT`): MySQL은 파티션 키가 PK에 들어가야 한다 (DC-102 A, 회원 C-236 A)', cache='-',
 delete='삭제하지 않음 (로그). 파티션 단위로 제거 (선행 4)',
 part=('월 단위 `RANGE COLUMNS` 파티션 (요청 일시 `REQUESTED_AT`, DC-28 A). '
        'Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고 기록한 달(추적 이벤트는 발생한 달)의 말일부터 12개월이 지난 파티션을 지우며(파티션 달 말일 + 12개월 < 오늘, DC-191 A, 배치 BT-30 A), 끝에 `MAXVALUE` 안전 파티션을 둔다 (DC-102 A, 회원 C-237 A)'), keep='기록한 달의 말일부터 12개월 (정책값 `DELIVERY_POLICY.COURIER_LOG_RETENTION`, 결제와 같음, 기산 DC-191 A)',
 cols=[
 ('식별', [
  ('COURIER_INTERFACE_LOG_ID','택배사 연동 로그 고유 식별 번호','Courier Interface Log Unique Identifier',ID,'N','','PK1','`AUTO_INCREMENT`.'),
  ('EXTERNAL_VENDOR_ID','택배사 외부 업체 식별 번호','Courier External Vendor Identifier',ID,'N','','IX (FK 없음)','로그라 FK를 걸지 않는다.'),
  cd('COURIER_API_TYPE_CD','택배사 연동 종류 코드','Courier Interface Type Code',n=30),
 ]),
 ('결과', [
  cd('API_CALL_RESULT_CD','호출 결과 코드','API Call Result Code',desc='웹훅 수신이면 우리 쪽 처리 결과.'),
  ('COURIER_RESULT_CD','택배사 결과 코드 (원래 값)','Courier Result Code (Raw)','VARCHAR(50)','Y','','',''),
  ('COURIER_RESULT_MESSAGE_CN','택배사 결과 메시지','Courier Result Message','VARCHAR(334)','Y','','','개인정보가 섞이면 가린 뒤 저장한다.'),
  ('HTTP_STATUS_VAL','HTTP 상태 값','HTTP Status Value','INT','Y','','','시간 초과면 NULL.'),
  cd('SIGNATURE_VERIFICATION_RESULT_CD','웹훅 서명 검증 결과 코드','Webhook Signature Verification Result Code','Y',
     desc='추적 웹훅 수신만. 불일치면 이벤트를 쓰지 않고 이 행만 남는다 (DC-20 B). 호출이면 NULL.'),
  ('REQUESTED_AT','요청 일시 (웹훅이면 수신 일시)','Requested At (Webhook: Received At)',TS,'N','','PK2','파티션 키.'),
  ('RESPONDED_AT','응답 일시','Responded At',TS,'Y','','',''),
  ('ELAPSED_MILLISECOND_CNT','소요 시간 (밀리초)','Elapsed Milliseconds','BIGINT','Y','','CK (>= 0)','NULL이면 통과.'),
 ]),
 ('대상', [
  ref('SHIPMENT_REQUEST_ID','관련 출고 요청 식별 번호','Related Shipment Request Identifier',desc='로그라 FK 없음 (파티션 테이블은 FK를 걸 수 없고(MY-7 A), 보존 기간도 다름).'),
  ref('SHIPMENT_WAYBILL_ID','관련 출고 운송장 식별 번호','Related Shipment Waybill Identifier'),
  ref('PICKUP_REQUEST_ID','관련 회수 요청 식별 번호','Related Pickup Request Identifier',desc='회수 접수·회수 추적 호출. 출고 쪽 두 컬럼과 동시에 채우지 않는다 (CK, DC-95 A).'),
  ref('PICKUP_WAYBILL_ID','관련 회수 운송장 식별 번호','Related Pickup Waybill Identifier',
      desc='출고 운송장과 회수 운송장은 `AUTO_INCREMENT`가 따로라 ID 값이 겹칠 수 있어 컬럼을 나눈다 (DC-94 B, DC-95 A).'),
  ('TRACKING_NO','관련 운송장 번호 (송장번호)','Related Waybill Tracking Number','VARCHAR(30)','Y','','IX',''),
  ('REQUEST_KEY_VAL','택배사 요청 중복 방지 키','Courier Request Idempotency Key','VARCHAR(64)','Y','','IX',
   '접수·발번 요청을 다시 보낼 때 같은 값을 보낸다. 출고 번호와 운송장 ID로 만든다 (세부 3-10).'),
 ]),
 ('원문 추적', [
  ('EXTERNAL_LOG_TRACE_VAL','외부 로그 추적 값','External Log Trace Value','VARCHAR(100)','Y','','','외부 로그 도구에서 원문을 찾는 키 (DC-19 A).'),
 ]),
 ],
 idx=['IX: `SHIPMENT_REQUEST_ID`, `SHIPMENT_WAYBILL_ID`, `PICKUP_REQUEST_ID`, `PICKUP_WAYBILL_ID`, `TRACKING_NO`, `REQUEST_KEY_VAL`, (`COURIER_API_TYPE_CD`, `API_CALL_RESULT_CD`, `REQUESTED_AT`) (연동 실패 감시)'],
 check=['연동 종류가 추적 수신이면 `SIGNATURE_VERIFICATION_RESULT_CD` NOT NULL, 다른 종류이면 NULL',
        '출고 쪽(`SHIPMENT_REQUEST_ID`, `SHIPMENT_WAYBILL_ID`) 중 하나라도 NOT NULL이면 회수 쪽(`PICKUP_REQUEST_ID`, `PICKUP_WAYBILL_ID`)은 둘 다 NULL (반대도 같음). 모두 NULL이면 통과 (대상 없는 주기 조회 등) (DC-95 A)'])

TABLE_GROUPS = [
 ('출고 요청·출고', ['DLV_SHIPMENT_REQUEST', 'DLV_SHIPMENT_REQUEST_ITEM', 'DLV_SHIPMENT']),
 ('출고 운송장·추적·사고', ['DLV_SHIPMENT_WAYBILL', 'DLV_SHIPMENT_WAYBILL_ITEM', 'DLV_SHIPMENT_TRACKING_EVENT', 'DLV_WAYBILL_ACCIDENT']),
 ('회수 요청·회수 접수', ['DLV_PICKUP_REQUEST', 'DLV_PICKUP_REQUEST_ITEM', 'DLV_PICKUP']),
 ('회수 운송장·추적·사고', ['DLV_PICKUP_WAYBILL', 'DLV_PICKUP_WAYBILL_ITEM', 'DLV_PICKUP_TRACKING_EVENT', 'DLV_PICKUP_WAYBILL_ACCIDENT']),
 ('이력', ['DLV_SHIPMENT_STATUS_HIST', 'DLV_PICKUP_STATUS_HIST']),
 ('기준 데이터', ['DLV_COURIER_RATE', 'DLV_REMOTE_AREA_POSTCODE']),
 ('연동', ['DLV_COURIER_INTERFACE_LOG']),
]

def vals(*v): return [(a, b, c, d, i) for i, (a, b, c, d) in enumerate(v, 1)]
EXC_DESC = ' · `ATTR2` '
CODES = {
 'SHIP_PICKUP_TYPE_CD': vals(('SHIP','출고 (창고 → 고객)','Shipment','출고 운송장 운임. 주문 출고, 교환·사고·반송 재발송'),('PICKUP','회수 (고객 → 창고)','Pickup','회수 운송장 운임. 반품·교환·수선 회수. 지정 택배 방문 회수만 (DC-35 B). 운임표에만 남음 (DC-91 A)')),
 'SHIPMENT_REQUEST_REASON_CD': vals(
   ('ORDER','주문 출고','Order Shipment','주문 상품·주문 사은품 대상'),
   ('EXCHANGE_RESHIPMENT','교환 재발송','Exchange Reshipment','클레임 상품 대상. 선행 회수 요청을 기다릴 수 있음 (DC-34 A, DC-92 A)'),
   ('ACCIDENT_RESHIPMENT','사고 재발송','Accident Reshipment','원인 사고 ID 필수'),
   ('COURIER_RETURN_RESHIPMENT','반송 재발송','Returned Waybill Reshipment','수령 거절·주소 불명으로 반송 완료된 운송장을 다시 보냄. 원인 운송장 ID 필수 (DC-33 A)'),
   ('MISSING_ITEM_RESHIPMENT','출고 누락 재발송','Missing Item Reshipment','창고가 박스에 빠뜨린 주문 상품·사은품을 다시 보냄. 원인 운송장 ID 필수. 택배사 사고가 아니다 (DC-37 A). 내부 목표 영업일 수 `ATTR1` = 2 (구현 IM-135 A, 공통 CM-40 A, 2026-12-19 DC-233 A로 확정)'),
   ('REPAIR_RESHIPMENT','수선 재발송','Repair Reshipment','수선을 마친 상품을 고객에게 보냄. 클레임 상품 대상. 수선 완료 때 만든다 (DC-39 B, DC-43 B)'),
   ('NON_ORDER','비주문 출고','Non-Order Shipment','협찬·임직원 샘플·보상품. 주문 없이 실물(SKU·비판매 품목)만 지정 (DC-40 A). 내부 목표 영업일 수 `ATTR1` = 3, 등록할 때 날짜를 직접 고르면 그 날짜 (DC-235 B)'),
   ('FREEBIE_FOLLOW_UP','사은품 후속 발송','Free Gift Follow-up Shipment','창고 피킹 때 모자라 결품 처리한 주문 사은품을 나중에 따로 보냄. 대상은 주문 사은품, 원인 운송장 없음, 요청 키 `FREEBIE:{주문 ID}:{순번}`. 2차 (DC-227 A, 창고 WC-167 A)')),
 'PICKUP_REASON_CD': vals(
   ('RETURN_PICKUP','반품 회수','Return Pickup','출고 요청 원인에서 옮김 (DC-91 A). 내부 목표 영업일 수 `ATTR1` = 1. 회사 안에서 밀린 일을 찾는 목표의 처음 값이고 고객 약속이나 법정 기한이 아니다 (DC-272 A)'),
   ('EXCHANGE_PICKUP','교환 회수','Exchange Pickup','교환 재발송 출고 요청이 기다릴 수 있음 (DC-34 A, DC-92 A). 내부 목표 영업일 수 `ATTR1` = 1. 회사 안에서 밀린 일을 찾는 목표의 처음 값이고 고객 약속이나 법정 기한이 아니다 (DC-272 A)'),
   ('REPAIR_PICKUP','수선 회수','Repair Pickup','클레임 유형 "수선"을 따라감 (DC-39 B). 내부 목표 영업일 수 `ATTR1` = 1. 회사 안에서 밀린 일을 찾는 목표의 처음 값이고 고객 약속이나 법정 기한이 아니다 (DC-272 A)')),
 'SHIPMENT_REQUEST_STATUS_CD': vals(
   ('WAITING_AVAILABLE_DATE','출고 가능일 대기','Waiting for Available Date','예약 상품. 약정 공급일까지'),
   ('WAITING_PICKUP_ARRIVAL','회수 도착 대기','Waiting for Pickup Arrival','교환 재발송. 선행 회수 요청(`DLV_PICKUP_REQUEST`)이 회수 완료가 될 때까지 (DC-34 A, DC-92 A). 회수 상태와 헷갈리지 않게 `WAITING_PICKUP`에서 이름을 바꿈 (DC-58 A)'),
   ('WAITING_STOCK','재고 입고 대기','Waiting for Stock','재고 할당에 실패했지만 적용 기한 안에 입고될 예정이라 기다림. 기한이 임박하면 예외 수동 처리(기한 임박)로 올리고, 입고되지 않으면 결품으로 공급 곤란 통지 (DC-52 B).'
   ' 진입은 결제 완료 때 요청 줄 중 하나라도 재고 확보가 입고 대기(입고 예정 배정 또는 보관 센터 확보)인 경우, 해제는 모든 줄의 남은 입고 대기 수량이 재고 실물 전환·할당(`WMS_INSPECT:`)이나 결품 해제(`PLAN_CANCEL:`, `INSPECT_SHORT:`)로 0이 될 때이고 남은 출고 수량이 있으면 출고 대기, 없으면 취소 (DC-170 A).' ' 보관 센터 재고로 확보한 주문도 결제 완료 때 이 상태로 만들고, 이동 입고를 확정해 재고가 할당으로 바꾸면 출고 대기로 바꾼다. 화면은 재고 확보의 창고로 창고 이동과 생산 입고를 나눈다 (DC-65 C)'),
   ('READY','출고 대기','Ready','창고에 작업 지시를 넘기기 전'),
   ('WAREHOUSE_WORKING','창고 작업 중','Warehouse Working','피킹·검수·포장은 WMS (DC-2 A). 고객 취소와 경합하면 WMS 작업 취소를 먼저 요청'),
   ('PARTIALLY_SHIPPED','일부 출고','Partially Shipped','분할 출고'),
   ('SHIPPED','출고 완료','Shipped','출고 + 결품 + 취소 수량 = 요청 수량이고 출고 수량 합계 >= 1. 하나도 나가지 않으면 출고 완료가 아니라 취소 (DC-50 A). 창고 확인 대기 취소 수량이 남은 줄이 있으면 일부 출고 그대로 (DC-150 A)'),
   ('CANCELED','취소','Canceled','')),
 'PICKUP_REQUEST_STATUS_CD': vals(
   ('PICKUP_READY','회수 접수 대기','Pickup Ready','클레임이 회수를 요청했고 아직 택배사 접수 전 (DC-58 A). 출고 요청 상태에서 옮김 (DC-91 A)'),
   ('PICKUP_BOOKED','회수 접수 완료','Pickup Booked','택배사에 접수됨. 기사 방문·집화·운송 중'),
   ('PICKUP_FAILED','회수 실패 (재접수 필요)','Pickup Failed','고객 부재 등. 재접수하면 회수 접수 완료로 돌아가고(새 회수 접수·회수 운송장, DC-22 A), 한도를 넘기면 예외 수동 처리(회수 재접수 한도 초과)'),
   ('PICKUP_COMPLETED','회수 완료 (창고 도착)','Pickup Completed','마지막 박스가 창고에 도착 (회수 운송장 배송 완료, DC-21 A). 끝 상태. 교환 재발송의 회수 도착 대기를 푼다'),
   ('CANCELED','취소','Canceled','클레임 철회 등')),
 'DELIVERY_SERVICE_TYPE_CD': vals(('STANDARD','일반 배송','Standard',''),('GUARANTEED_ARRIVAL','도착 보장','Guaranteed Arrival','약정 도착일 필수. 조건은 `ATTR1`~`ATTR3`(주문 마감 시각, 약정 일수, 보상 방식) (DC-4 A)')),
 'NON_ORDER_TYPE_CD': vals(
   ('SPONSORSHIP','협찬','Sponsorship','인플루언서 등 협찬품. `ATTR1` = `ADVERTISING_EXPENSE`(광고선전비, DC-206 A)'),
   ('EMPLOYEE_SAMPLE','임직원 샘플','Employee Sample','`ATTR1` = `SAMPLE_EXPENSE`(견본비, DC-206 A)'),
   ('COMPENSATION','보상품','Compensation Item','클레임 보상으로 보내는 물건. `CLAIM_ID` 필수 (CK). `ATTR1` = `CUSTOMER_COMPENSATION`(고객 보상비, DC-206 A)'),
   ('OTHER','기타','Other','사유는 관리자 작업 로그. `ATTR1` = `FREIGHT_EXPENSE`(운반비, DC-206 A)')),
 'TARGET_TYPE_CD': vals(
   ('ORDER_ITEM','주문 상품','Order Item','생성 컬럼 계산값 (DC-48 B, 표기 DC-131 A)'),
   ('ORDER_FREEBIE','주문 사은품','Order Freebie',''),
   ('CLAIM_ITEM','클레임 상품','Claim Item','사은품 반환 행 포함 (DC-46 A)'),
   ('NONE','대상 없음','None','비주문 출고 (DC-40 A)')),
 'PROMISED_SUPPLY_BASIS_CD': vals(
   ('PREORDER','예약 상품','Pre-Order','출고 예정일 (상품 PC-42 B)'),
   ('GIFT','선물 수락','Gift Acceptance','수락일 + 3영업일 (주문 8-4 A)'),
   ('OTHER','기타','Other','')),
 'HISTORY_EVENT_TYPE_CD': vals(
   ('CREATED','최초 생성','Created','전 상태 NULL'),
   ('STATUS_CHANGED','상태 전이','Status Changed','전 ≠ 후'),
   ('HOLD_APPLIED','보류 적용','Hold Applied','출고 요청 대상만. 이 행이 보류 1건 (DC-142 A)'),
   ('HOLD_RELEASED','보류 해제','Hold Released','출고 요청 대상만. 해제한 보류 적용 행을 가리킨다'),
   ('DISPATCH_CANCEL_REQUESTED','출발 전 취소 요청','Dispatch Cancel Requested','출고 대상만. 확정은 상태 전이(출발 전 취소) (DC-115 A)'),
   ('DISPATCH_CANCEL_REVOKED','출발 전 취소 요청 철회','Dispatch Cancel Withdrawn','출고 대상만. 이미 떠나 취소하지 못해 요청을 비움'),
   ('CORRECTION','정정','Correction','원래 이력 행을 가리킨다. 회수 상태 이력은 최초 생성·상태 전이·정정만 (DC-147 A)')),
 'STATUS_CHANGE_REASON_CD': vals(
   ('REQUEST_CREATED','요청 생성','Request Created','출고 요청'),
   ('AVAILABLE_DATE_REACHED','출고 가능일 도래','Available Date Reached','출고 요청'),
   ('PICKUP_ARRIVED','선행 회수 도착','Preceding Pickup Arrived','출고 요청 (DC-58 A)'),
   ('STOCK_SECURED','재고 확보','Stock Secured','출고 요청'),
   ('WAREHOUSE_RELEASED','창고 작업 지시','Warehouse Released','출고 요청'),
   ('WAREHOUSE_WORK_CANCELED','창고 작업 취소','Warehouse Work Canceled','출고 요청. WMS 작업 전체 취소를 확인해 창고 작업 중 → 출고 대기로 되돌림. 출고 수량 0이고 이 요청을 담은 운송장이 없을 때만 (DC-184 A)'),
   ('SHIPPED','출고','Shipped','출고 요청. 묶인 출고가 창고를 출발해 일부 출고·출고 완료'),
   ('OUT_OF_STOCK','결품','Out of Stock','출고 요청 (DC-50 A, DC-107 A)'),
   ('ORDER_CANCELED','주문 취소','Order Canceled','출고 요청'),
   ('CLAIM_WITHDRAWN','클레임 철회','Claim Withdrawn','출고 요청'),
   ('RESHIPMENT_REVOKED','재발송 철회','Reshipment Withdrawn','출고 요청 (DC-110 B)'),
   ('WAYBILL_ISSUED','송장 발급','Invoice Issued','출고 (출발 대기로 생성)'),
   ('DISPATCHED','창고 출발','Dispatched','출고'),
   ('COURIER_EVENT_APPLIED','택배사 이벤트 반영','Courier Event Applied','출고'),
   ('DISPATCH_CANCELED','출발 전 취소','Dispatch Canceled','출고. 취소 요청·철회·확정 행 (DC-115 A)'),
   ('DISPATCH_VOIDED','출고 확정 무효','Dispatch Voided','출고, 그리고 무효로 출고 수량이 줄어 다시 판정한 출고 요청(출고 합계 1 이상 일부 출고, 0이면 창고 작업 중, DC-185 A) (DC-119 A)'),
   ('ACCIDENT_RESULT','사고 조사 결과','Accident Result','출고'),
   ('HOLD_CHANGED','보류 변경','Hold Changed','출고 요청. 보류 적용·해제 행. 사유는 보류 사유·해제 사유 컬럼 (반영 때 보충)'),
   ('ADMIN_ACTION','관리자 처리','Admin Action','설명 필수'),
   ('CORRECTION','정정','Correction',''),
   ('OTHER','기타','Other','설명 필수')),
 'HOLD_RELEASE_REASON_CD': vals(
   ('REVIEW_CLEARED','확인 완료','Review Cleared','주문 보류 해제 사유와 같다 (주문 OC-124 C)'),
   ('CUSTOMER_REQUEST_REVOKED','고객 요청 철회','Customer Withdrawn',''),
   ('ORDER_CLOSED','주문 종료로 자동 해제','Order Closed',''),
   ('OTHER','기타','Other','설명 필수')),
 'STATUS_CORRECTION_TYPE_CD': vals(
   ('ADMIN_ENTRY_ERROR','관리자 입력 오류','Admin Entry Error',''),
   ('SYSTEM_ERROR','시스템·연동 오반영','System Error',''),
   ('OTHER','기타','Other','설명 필수')),
 'PICKUP_STATUS_CHANGE_REASON_CD': vals(
   ('PICKUP_REQUEST_CREATED','요청 생성','Pickup Request Created','회수 요청'),
   ('PICKUP_BOOKED','회수 접수','Pickup Booked',''),
   ('VISIT_FAILED','방문 실패','Visit Failed',''),
   ('PICKUP_REBOOKED','재접수','Pickup Rebooked','DC-22 A'),
   ('PICKUP_DEPARTED','회수 출발','Pickup Departed','집화'),
   ('WAREHOUSE_ARRIVED','창고 도착','Warehouse Arrived','반환받은 날 (DC-21 A)'),
   ('CLAIM_WITHDRAWN','클레임 철회','Claim Withdrawn',''),
   ('ACCIDENT_RESULT','사고 조사 결과','Accident Result',''),
   ('ADMIN_ACTION','관리자 처리','Admin Action','설명 필수'),
   ('CORRECTION','정정','Correction',''),
   ('OTHER','기타','Other','설명 필수')),
 'SHIPMENT_HOLD_REASON_CD': vals(
   ('PAYMENT_EXCEPTION','결제 예외','Payment Exception','결제 예외 수동 처리 대상 (결제 PYC-58)'),
   ('CANCEL_REQUESTED','취소 접수','Cancel Requested','고객 취소 요청 처리 중'),
   ('ADDRESS_CHANGE','배송지 변경','Address Change','출고 전 변경 (주문 5-5 A)'),
   ('ADDRESS_CHECK','배송지 확인 필요','Address Check',''),
   ('ORIGINAL_DELIVERED','원래 박스 인도 확인','Original Box Delivered','분실 처리한 원래 운송장이 배송 완료로 정정되어, 그 운송장·사고를 가리키는 출발 전 재발송 요청을 보류. 고객센터가 재발송 철회로 취소하거나 보류를 푼다 (DC-129 A)'),
   ('ORDER_HOLD','주문 보류','Order Hold','주문 `HOLD_REASON_CD` (재판매 의심 등)'),
   ('OTHER','기타','Other','변경 사유 필수')),
 'SHIPMENT_REQUEST_CANCEL_REASON_CD': vals(
   ('ORDER_CANCELED','주문 취소','Order Canceled',''),('CLAIM_WITHDRAWN','클레임 철회','Claim Withdrawn','교환·수선 재발송'),
   ('OUT_OF_STOCK','결품','Out of Stock','공급 곤란 통지 (15조 2항). 요청 전량이 결품이면 이 사유로 요청을 취소한다 (DC-50 A). 요청 상품의 최근 줄 취소 사유에는 쓰지 않는다 (CK, DC-110 B)'),
   ('RESHIPMENT_REVOKED','재발송 철회','Reshipment Withdrawn','고객이 상품을 찾는 등으로 사고·반송·출고 누락 재발송을 철회 (DC-110 B)'),('OTHER','기타','Other','')),
 'PICKUP_REQUEST_CANCEL_REASON_CD': vals(
   ('CLAIM_WITHDRAWN','클레임 철회','Claim Withdrawn','고객이 반품·교환·수선을 철회'),('OTHER','기타','Other','내용은 관리자 작업 로그'),
   ('CUSTOMER_SEND','고객이 직접 보냄','Customer Send','반품은 그대로 두고 택배 회수만 취소. 철회로 세지 않는다 (DC-273 B)')),
 'LAST_PICKUP_FAILURE_REASON_CD': vals(
   ('CUSTOMER_ABSENT','고객 부재','Customer Absent',''),('ITEM_NOT_READY','상품 미준비','Item Not Ready',''),
   ('ADDRESS_ERROR','주소 오류','Address Error',''),('CUSTOMER_REFUSED','고객 거부','Customer Refused',''),
   ('COURIER_MISSED','택배사 미방문','Courier Missed',''),('OTHER','기타','Other','')),
 'REQUEST_MANUAL_CHECK_REASON_CD': vals(
   ('SHIP_DUE_EXCEEDED','출고 기한 초과','Ship Due Exceeded','적용 기한(15조 1항 3영업일 또는 약정일)을 넘김. 지연 안내와 공급 곤란 판단' + EXC_DESC + 'LEGAL_DEADLINE'),
   ('SHIP_DUE_APPROACHING','출고 기한 임박','Ship Due Approaching','정책값 `DELIVERY_POLICY.SHIP_DUE_APPROACHING_HOURS` 시간 안에 기한이 옴' + EXC_DESC + 'LEGAL_DEADLINE'),
   ('GUARANTEE_AT_RISK','도착 보장 위험','Guarantee at Risk','도착 보장 출고 마감 일시까지 출고하지 못함 (DC-55 A)' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('INTERNAL_TARGET_EXCEEDED','내부 목표 초과','Internal Target Exceeded','재발송·비주문 출고가 내부 목표 출고 일자를 넘김 (DC-54 A). 법정 기한 건과 정렬 그룹을 나눈다' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('COURIER_INTERFACE_FAILED','택배사 연동 실패','Courier Interface Failed','발번·접수 재시도 한도 초과' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('OTHER','기타','Other','내용은 관리자 작업 로그. 늘면 새 값으로 올린다' + EXC_DESC + 'OTHER')),
 'PICKUP_MANUAL_CHECK_REASON_CD': vals(
   ('PICKUP_RETRY_LIMIT_EXCEEDED','회수 재접수 한도 초과','Pickup Retry Limit Exceeded','DC-22 A. 반품 환급 기한과 연결. 출고 요청 사유에서 옮김 (DC-93 A)' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('INTERNAL_TARGET_EXCEEDED','내부 목표 초과','Internal Target Exceeded','내부 목표 회수 접수 일자를 넘김' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('COURIER_INTERFACE_FAILED','택배사 연동 실패','Courier Interface Failed','회수 접수 재시도 한도 초과' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('OTHER','기타','Other','내용은 관리자 작업 로그' + EXC_DESC + 'OTHER')),
 'SHIPMENT_STATUS_CD': vals(
   ('AWAITING_DISPATCH','출발 대기','Awaiting Dispatch','송장을 발급해 박스에 붙였지만 아직 창고에 있음. `SHIPPED_AT` NULL. 출발 전 취소는 재고를 되돌릴 필요가 없다 (DC-64 A)'),
   ('SHIPPED','출고 (창고 출발)','Shipped',''),
   ('IN_TRANSIT','배송 중','In Transit',''),
   ('PARTIALLY_DELIVERED','일부 배송 완료','Partially Delivered','박스 여러 개 중 일부'),
   ('DELIVERED','배송 완료','Delivered',''),
   ('COURIER_RETURNING','반송 중','Returning','수령 거절·주소 불명 (세부 2-8)'),
   ('COURIER_RETURNED','반송 완료','Returned','유효 운송장이 모두 반송 완료 (DC-116 A)'),
   ('LOST','분실','Lost','유효 운송장이 모두 분실 확정 (DC-116 A)'),
   ('CLOSED_MIXED','혼합 종결','Closed with Mixed Results','유효 운송장이 모두 최종 결과(배송 완료·반송 완료·분실)인데 섞임. 예: 박스 A 배송 완료, 박스 B 반송 완료 (DC-116 A)'),
   ('CANCELED_BEFORE_DISPATCH','출발 전 취소','Canceled before Dispatch','송장을 발급했으나 창고를 떠나기 전에 닫음. `SHIPPED_AT` NULL (DC-115 A)'),
   ('DISPATCH_VOIDED','출고 확정 무효','Dispatch Voided','출발로 확정했으나 박스가 하나도 나가지 않음. 재고·요청·주문 출고 반영을 함께 되돌림 (DC-119 A)')),
 'PICKUP_STATUS_CD': vals(
   ('PICKUP_REQUESTED','회수 접수','Pickup Requested','출고 상태에서 옮김 (DC-91 A)'),
   ('PICKUP_FAILED','회수 실패','Pickup Failed','재접수는 새 회수 접수 (DC-22 A)'),
   ('IN_TRANSIT','배송 중','In Transit','집화 뒤 창고로 오는 중'),
   ('DELIVERED','배송 완료 (창고 도착)','Delivered','')),
 'DELIVERY_PLACE_CD': vals(('DOOR','문 앞','Front Door','회원 코드 그룹'),('SECURITY_OFFICE','경비실','Security Office',''),('PARCEL_LOCKER','택배함','Parcel Locker',''),('IN_PERSON','직접 수령','In Person',''),('OTHER','기타','Other','배송 요청 사항 필수')),
 'REMOTE_AREA_CD': vals(('NONE','해당 없음','None','주문 코드 그룹'),('JEJU','제주','Jeju',''),('ISLAND_MOUNTAIN','도서산간 (제주 외)','Island or Mountain Area','')),
 'SHIPMENT_WAYBILL_STATUS_CD': vals(
   ('WAYBILL_ISSUED','송장 발번','Tracking Number Issued',''),('PICKED_UP','집화','Picked Up',''),('IN_TRANSIT','이동 중','In Transit',''),
   ('OUT_FOR_DELIVERY','배송 출발','Out for Delivery',''),('DELIVERED','배송 완료','Delivered',''),
   ('DELIVERY_FAILED','배송 실패 (부재 등)','Delivery Failed','재배송 이벤트가 오면 다시 진행'),
   ('COURIER_RETURNING','반송 중','Returning',''),('COURIER_RETURNED','반송 완료','Returned',''),
   ('LOST','분실','Lost','사고 행 생성'),('WAYBILL_CANCELED','송장 취소','Tracking Number Canceled','재발번 전 행 (DC-8 A)')),
 'PICKUP_WAYBILL_STATUS_CD': vals(
   ('INVOICE_ISSUED','송장 발번','Tracking Number Issued','회수 접수 때'),('PICKED_UP','집화 (기사 수거)','Picked Up',''),('IN_TRANSIT','이동 중','In Transit',''),
   ('DELIVERED','배송 완료 (창고 도착)','Delivered','반환받은 날 (DC-21 A)'),
   ('PICKUP_FAILED','회수 실패','Pickup Failed','고객 부재 등. 출고 운송장 상태에서 옮김 (DC-91 A)'),
   ('LOST','분실','Lost','회수 배송 사고 행 생성'),('INVOICE_CANCELED','송장 취소','Tracking Number Canceled','재발번 전 행 (DC-8 A와 같은 방식)')),
 'DELIVERY_HANDOVER_METHOD_CD': vals(('SELF','본인 수령','Recipient',''),('PROXY','대리인 수령','Proxy','택배 표준약관 15조'),('SECURITY_OFFICE','경비실','Security Office',''),
   ('PARCEL_LOCKER','택배함','Parcel Locker',''),('DOOR','문 앞','Front Door','')),
 'BOX_SIZE_CD': vals(('SMALL','소','Small','상품 코드 그룹 [확인 필요: 택배사 규격]'),('MEDIUM','중','Medium',''),('LARGE','대','Large',''),('EXTRA_LARGE','특대','Extra Large','')),
 'FREIGHT_BEARER_CD': vals(('COMPANY','회사','Company','출고, 회사 귀책 반품 (18조 10항)'),('CUSTOMER','고객','Customer','단순 변심 반품 (18조 9항). 금액은 클레임')),
 'SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD': vals(
   ('GUARANTEE_VIOLATED','도착 보장 위반','Guarantee Violated','약정 도착일까지 배송 완료가 아님. 보상은 클레임·프로모션' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('TRACKING_STALLED','추적 멈춤','Tracking Stalled','정책값 `DELIVERY_POLICY.TRACKING_STALLED_HOURS` 시간 동안 새 이벤트 없음 (세부 4-10)' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('COURIER_CODE_UNMAPPED','택배사 코드 대응 없음','Courier Code Unmapped','공통코드에 대응을 더한 뒤 다시 처리 (DC-20 B)' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('COURIER_INTERFACE_FAILED','택배사 연동 실패','Courier Interface Failed','운송 중지·조회 재시도 한도 초과' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('COURIER_RECONCILIATION_MISMATCH','택배사 대사 불일치','Courier Reconciliation Mismatch','청구 대사는 정산 (세부 1-32). 같은 택배사 이벤트 식별값인데 발생 일시가 다르게 온 경우도 (DC-133 A)' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('ADDRESS_CHECK','배송지 확인 필요','Address Check','배송 실패 사유가 주소 확인 필요. 고객센터가 고객에게 주소를 확인 (DC-137 A)' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('SHORTAGE_AFTER_PURCHASE_CONFIRM','구매 확정 뒤 미수령 확정','Shortage Confirmed After Purchase Confirmation','구매 확정된 주문 상품의 미수령을 확정함. 배송 완료를 되돌리지 않고 고객센터가 재발송·환급을 처리 (DC-152 A)' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('OTHER','기타','Other','' + EXC_DESC + 'OTHER')),
 'PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD': vals(
   ('TRACKING_STALLED','추적 멈춤','Tracking Stalled','정책값 `DELIVERY_POLICY.TRACKING_STALLED_HOURS` 시간 동안 새 이벤트 없음' + EXC_DESC + 'CUSTOMER_PROMISE'),
   ('COURIER_CODE_UNMAPPED','택배사 코드 대응 없음','Courier Code Unmapped','공통코드에 대응을 더한 뒤 다시 처리 (DC-20 B와 같은 방식)' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('COURIER_INTERFACE_FAILED','택배사 연동 실패','Courier Interface Failed','조회 재시도 한도 초과' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('COURIER_RECONCILIATION_MISMATCH','택배사 대사 불일치','Courier Reconciliation Mismatch','청구 대사는 정산' + EXC_DESC + 'EXTERNAL_SYNC'),
   ('OTHER','기타','Other','' + EXC_DESC + 'OTHER')),
 'PACK_VERIFICATION_METHOD_CD': vals(('BARCODE_SCAN','바코드 스캔 확인','Barcode Scan','박스 안 모든 줄을 스캔으로 확인 (DC-77 B)'),
   ('MANUAL_COUNT','수기 실물 확인','Manual Count','바코드가 없는 사은품 등 한 줄이라도 눈으로 세었음')),
 'SHORTAGE_CAUSE_CD': vals(('WAREHOUSE_OMISSION','창고 포장 누락','Warehouse Omission','창고가 박스에 빠뜨림. 출고 누락 재발송 (DC-37 A, DC-73 B)'),
   ('COURIER_PARTIAL_LOSS','운송 중 일부 분실','Courier Partial Loss','택배사 사고 (일부 멸실). 사고 재발송'),
   ('NO_SHORTAGE','누락 없음','No Shortage','미수령 수량 0. 훼손만 확정했거나 조사 결과 누락이 없음 (DC-125 A). 운송 중 훼손은 훼손 원인 코드로 옮김')),
 'DAMAGE_CAUSE_CD': vals(('COURIER_DAMAGE','운송 중 훼손','Courier Damage','택배사 사고 (훼손). 배상 청구 대상 (DC-125 A, 미수령 원인 코드에서 옮김)'),
   ('PACKING_DAMAGE','창고 포장 불량','Warehouse Packing Damage','완충재 부족 등 창고 귀책. 택배사 배상 청구 대상이 아님 (DC-125 A)'),('OTHER','기타','Other','')),
 'COURIER_RETURNED_QTY_STATUS_CD': vals(('PROVISIONAL','임시','Provisional','반송 완료 때 담은 수량으로 넣은 값 (DC-127 A)'),
   ('ALLOCATION_PENDING','배정 대기','Allocation Pending','창고 계수가 달라 합포장 줄별 배정을 기다림'),('FINALIZED','확정','Finalized','반송 재발송·취소 환급의 근거')),
 'COURIER_RETURN_ALLOCATION_BASIS_CD': vals(('COUNT_MATCH','전량 대조 일치','Count Match','줄별 수량이 명세와 모두 맞음 (DC-127 A)'),
   ('ITEM_LABEL_MATCH','상품 라벨 식별','Item Label Match','라벨·태그로 주문 몫을 식별'),('APPROVED_ALLOCATION','운영 승인 배분','Approved Allocation','식별이 안 되어 승인한 기준으로 배분. 경위는 관리자 작업 로그')),
 'EVENT_SOURCE_CD': vals(('COURIER','택배사','Courier','웹훅·주기 조회 (DC-20 B)'),('ADMIN_CORRECTION','관리자 정정','Admin Correction','정정 대상·사유 필수 (세부 4-9)'),('SYSTEM','시스템','System','송장 발번·취소 등')),
 'ACCIDENT_TYPE_CD': vals(('TOTAL_LOSS','전부 멸실','Total Loss',''),('PARTIAL_LOSS','일부 멸실','Partial Loss','14일 통지 기한'),('DAMAGE','훼손','Damage','14일 통지 기한'),
   ('DELAY','연착','Delay',''),('MISDELIVERY','오배송','Misdelivery','택배사가 다른 곳에 배달. 창고가 다른 상품을 넣은 오출고는 사고가 아니라 클레임 교환(판매자 귀책) (DC-38 A)')),
 'ACCIDENT_STATUS_CD': vals(('RECEIVED','접수','Received',''),('COURIER_NOTIFIED','택배사 통지','Courier Notified',''),('COURIER_ACCEPTED','택배사 접수 확인','Courier Accepted','접수 번호·확인 일시 필수 (DC-207 A, DC-210 A)'),
   ('COMPENSATION_CLAIMED','배상 청구','Compensation Claimed','청구 일시 필수'),('COMPENSATION_DECIDED','배상 결정','Compensation Decided','결정 3칸 필수. 받은 금액이 승인액보다 적으면 미수령 (DC-210 A)'),
   ('CLOSED','종결','Closed','종결 일시·사유 필수 (DC-218 A). 배상 완료 `COMPENSATED`·배상 거절 `COMPENSATION_REJECTED`는 DC-210 A로 빼고 결정 코드로 옮김')),
 'DETECTION_METHOD_CD': vals(('COURIER_NOTICE','택배사 통지','Courier Notice',''),('CUSTOMER_REPORT','고객 신고','Customer Report',''),('RETURN_INSPECTION','회수 검수','Return Inspection','')),
 'DEADLINE_BASE_TYPE_CD': vals(('ACTUAL_RECEIPT','실제 수령일','Actual Receipt Date','전부 멸실이 아닌 유형'),('EXPECTED_DELIVERY','인도 예정일','Expected Delivery Date','전부 멸실 (택배 표준약관 25조 2항)')),
 'COMPENSATION_DECISION_CD': vals(('APPROVED_FULL','전액 승인','Approved in Full','승인액 = 청구액'),('APPROVED_PARTIAL','일부 승인','Approved in Part','0 < 승인액 < 청구액'),('REJECTED','전액 거절','Rejected','승인액 0, 거절 사유 필수')),
 'EXPECTED_COMPENSATION_METHOD_CD': vals(('BANK_TRANSFER','계좌 입금','Bank Transfer',''),('FREIGHT_OFFSET','운임 상계','Freight Offset','청구서 상계 줄 (정산 WC-33 A)'),('MIXED','입금·상계 혼합','Mixed','')),
 'ACCIDENT_CLOSE_REASON_CD': vals(('SETTLEMENT_CONFIRMED','배상 대사 완료','Settlement Confirmed','받은 금액 = 승인 배상액'),('REJECTION_ACCEPTED','거절 수용','Rejection Accepted','결정 코드 전액 거절'),
   ('CLAIM_WITHDRAWN','청구 철회','Claim Withdrawn','물건을 찾음 등'),('NO_LOSS','손해 없음','No Loss','연착 박스 도착 등'),('LIABILITY_EXPIRED','책임 기간 경과','Liability Expired','택배 표준약관 25조'),('DUPLICATE_CASE','중복 접수','Duplicate Case','같은 사고를 두 번 등록')),
 'COURIER_API_TYPE_CD': vals(('ISSUE_TRACKING_NO','송장 발번','Issue Tracking Number','T-6 A'),('BOOK_PICKUP','집화 접수','Book Pickup',''),('BOOK_RETURN_PICKUP','회수 접수','Book Return Pickup','회수 요청·회수 운송장 ID를 채움 (DC-95 A)'),
   ('STOP_SHIPMENT','운송 중지','Stop Shipment','출고 뒤 취소'),('CANCEL_TRACKING_NO','송장 취소','Cancel Tracking Number','DC-8 A'),('TRACKING_INQUIRY','추적 조회','Tracking Inquiry','누락 보완 주기 조회'),
   ('TRACKING_WEBHOOK','추적 수신 (웹훅)','Tracking Webhook','DC-20 B')),
 'API_CALL_RESULT_CD': vals(('SUCCESS','성공','Success',''),('FAILURE','실패 응답','Failure',''),('TIMEOUT','시간 초과','Timeout',''),('NETWORK_ERROR','통신 오류','Network Error','')),
 'SIGNATURE_VERIFICATION_RESULT_CD': vals(('VALID','일치','Valid',''),('INVALID','불일치','Invalid','이벤트를 쓰지 않음'),('NOT_APPLICABLE','해당 없음','Not Applicable','택배사가 서명을 주지 않음 [확인 필요: 택배사 API]')),
 'PII_RETENTION_REASON_CD': vals(('ORDER_TRANSACTION','거래 기록 5년 (주문 값 복사)','Order Transaction Record','전자상거래법 시행령 6조. 주문 값 복사 (DC-27 B)'),('MINOR_ORDER','미성년 주문 (주문 값 복사)','Minor Order','주문 10-2 A 계산식'),
   ('NON_ORDER_DELIVERY','비주문 출고 (배송 완료 + 1년)','Non-Order Shipment Delivery','판매 거래가 아니라 공급 기록 5년 의무가 없다는 해석. 택배사 책임 1년에 맞춤 (DC-41 A) [확인 필요: 법무]. 이 기간은 개인정보에만 쓰고 행은 재고 원장과 같은 때까지 둔다 (DC-229 A)')),
}
CODES['PICKUP_PLACE_CD'] = CODES['DELIVERY_PLACE_CD']  # 회수 장소: 회원 수령 장소 그룹 재사용 (DC-85 A)
CODES['SHIPMENT_CANCEL_REASON_CD'] = vals(('ORDER_CANCELED','주문 취소','Order Canceled','묶인 주문 상품이 모두 취소됨 (DC-115 A)'),
   ('ADDRESS_CHANGED','배송지 변경','Delivery Address Changed','합포장 출고에서 일부 주문만 배송지가 바뀜. 주문별로 새 출고 (DC-122 A). 모두 같은 새 주소면 취소하지 않고 배송지 버전을 올림 (DC-118 B)'),
   ('SHIPMENT_REBUILT','출고 재구성','Shipment Rebuilt','합포장 해체, 박스 재구성 등 (DC-115 A)'),('OTHER','기타','Other',''))
CODES['DISPATCH_VOID_REASON_CD'] = vals(('NOT_LOADED','상차 누락','Not Loaded','확정했으나 박스가 집화 차량에 실리지 않음 (DC-119 A)'),
   ('WRONG_CONFIRM','잘못 확정','Wrong Confirmation','다른 출고를 잘못 확정함'),('OTHER','기타','Other',''))
CODES['SHIPMENT_MANUAL_CHECK_REASON_CD'] = vals(('STOCK_MISMATCH','재고 창고·SKU 불일치','Stock Warehouse or SKU Mismatch','출발 전 확보 현재고 확인 실패 (DC-76 B)'),
   ('REQUEST_HELD','묶인 요청 보류','Bundled Request on Hold','출발 트랜잭션이 묶인 출고 요청의 보류를 다시 확인해 막음 (DC-118 B)'),
   ('LABEL_ADDRESS_MISMATCH','송장 배송지 버전 불일치','Label Address Version Mismatch','유효 운송장의 송장 배송지 버전이 출고와 다름 (DC-118 B)'),
   ('PACK_NOT_VERIFIED','포장 확인 누락','Pack Not Verified','포장 확인을 채우지 않은 유효 운송장이 있음 (DC-77 B)'),
   ('DISPATCH_STALLED','출발 대기 정체','Dispatch Stalled','출발 대기가 정책값 `DELIVERY_POLICY.DISPATCH_STALLED_HOURS` 시간을 넘김 (DC-121 A)'),
   ('CANCEL_STALLED','취소 확인 지연','Cancellation Confirmation Stalled','출발 전 취소 요청 뒤 창고 확인이 늦음 (DC-115 A)'),('OTHER','기타','Other',''))
CODES['LAST_CANCEL_REASON_CD'] = CODES['SHIPMENT_REQUEST_CANCEL_REASON_CD']  # 최근 줄 취소 사유: 출고 요청 취소 사유 재사용 (DC-110 B)
CODES['RESHIPMENT_BASIS_CD'] = vals(('SHORTAGE','미수령 보충','Shortage Recovery','출고 누락·운송 중 일부 분실로 받지 못한 수량을 채움. 미수령 보충 재발송 수량 캐시 (DC-123 A). 배송 완료 집계에 넣는다 (DC-106 A)'),
   ('DAMAGE_REPLACEMENT','훼손 대체','Damage Replacement','받았지만 훼손된 상품을 대체. 훼손 대체 재발송 수량 캐시 (DC-123 A). 이미 받은 수량이라 배송 완료 집계에서 뺀다 (DC-106 A)'),
   ('WHOLE_BOX','박스 전체','Whole Box','반송 재발송, 박스 전체 분실 사고 재발송. 박스 전체 재발송 수량 캐시. 배송 완료 집계에 넣는다 (DC-106 A, DC-103 재확인 B)'))
CODES['LAST_OUT_OF_STOCK_REASON_CD'] = vals(('PICKING_SHORTAGE','피킹 결품','Picking Shortage','피킹 때 실물이 없거나 불량. 결품 처리 키 `DLV_PICK:요청 상품 ID:WMS 결품 통지 번호` (DC-107 재확인 A). 2차에는 통지 번호가 창고 피킹 줄 `SHORTAGE_NOTICE_NO`이고, 피킹 결품 확정 트랜잭션에서 배송 결품 처리까지 한 번에 한다 (DC-226 A, 창고 WC-162 A)'),
   ('STOCKTAKE_SHORTAGE','실사 부족','Stocktake Shortage','재고 실사로 부족이 확정됨. 결품 처리 키는 재고의 `WMS_COUNT:` 키 (재고 IC-187 A)'),
   ('INBOUND_FAILED','입고 무산','Inbound Failed','기다리던 입고 예정이 취소·지연되어 기한 안에 공급할 수 없음 (DC-52 B). 결품 처리 키는 재고의 `PLAN_CANCEL:` 키'),
   ('INSPECTION_SHORTAGE','검수 양품 부족','Inspection Shortage','창고 이동 도착 검수에서 양품이 확보보다 적어 재고가 넘는 확보를 공급 곤란으로 해제함(1차는 창고 이동만, 재고 IC-471 A·IC-476 A). 결품 처리 키는 재고의 `INSPECT_SHORT:{입고 예정 ID}:` 키 (DC-169 A)'))
# 다른 도메인의 코드 그룹을 그대로 쓰는 컬럼 (값 행 옆에 그룹을 적는다)
CODES['COURIER_INGEST_CHANNEL_CD'] = vals(('WEBHOOK','웹훅','Webhook','택배사가 보낸 웹훅으로 처음 받음 (DC-132 A)'),('POLLING','주기 조회','Polling','주기 조회에서 처음 발견. 웹훅 누락 지표 (DC-132 A, DC-20 B)'))
CODES['STATUS_DECISION_CD'] = vals(('APPLIED','반영','Applied','운송장 상태와 근거 일시를 바꿈. (DC-134 A)'),
   ('STATUS_UNCHANGED','변경 없음','Status Unchanged','현재 상태와 같아 바꿀 것이 없음'),('STALE_EVENT','지난 이벤트','Stale Event','발생 일시가 현재 상태 근거보다 앞섬. 이력만 (DC-13 A)'),
   ('UNMAPPED_CODE','대응 없음','Unmapped Code','택배사 코드 대응이 없음. 대응을 더한 뒤 다시 판정 (DC-20 B)'),('CANCELED_WAYBILL','취소 송장','Canceled Waybill','송장 취소된 운송장의 이벤트. 고객센터 확인'),
   ('INVALID_TRANSITION','허용 안 되는 변경','Invalid Transition','예: 배송 완료를 일반 집화 이벤트로 되돌림'),('ORDER_UNCERTAIN','순서 확인 필요','Order Uncertain','같은 발생 일시 이벤트의 선후를 가를 순번이 없음'))
CODES['WAYBILL_STATUS_CD'] = CODES['SHIPMENT_WAYBILL_STATUS_CD']  # 2차 추적 이벤트 대응 운송장 상태: 출고 운송장 상태 재사용 (명명 NS)
CODES['RECEIPT_METHOD_CD'] = CODES['DELIVERY_HANDOVER_METHOD_CD']  # 2차 추적 이벤트 수령 방법: 인도 방법 재사용 (명명 NS)
CODES['PREVIOUS_WAYBILL_STATUS_CD'] = CODES['SHIPMENT_WAYBILL_STATUS_CD']  # 판정 직전 운송장 상태: 운송장 상태 재사용 (DC-134 A)
CODES['PREVIOUS_PICKUP_WAYBILL_STATUS_CD'] = CODES['PICKUP_WAYBILL_STATUS_CD']  # 판정 직전 회수 운송장 상태 (DC-139 A)
CODES['CORRECTION_TARGET_TYPE_CD'] = vals(('STORED_EVENT','보존 이벤트','Stored Event','보존 중인 추적 이벤트를 가리켜 정정 (DC-135 A)'),
   ('WAYBILL_RECORD','운송장 기록','Waybill Record','가리킬 이벤트가 없음(1차 수기 배송 완료, 12개월이 지나 지운 이벤트). 운송장에 남은 기록을 고침 (DC-135 A)'))
CODES['CORRECTION_ACTION_CD'] = vals(('REPLACE_STATUS','상태 변경','Replace Status','운송장 상태를 바꿈 (DC-136 A)'),
   ('CORRECT_OCCURRED_AT','발생 시각 수정','Correct Occurred At','실제 집화·배달 시각을 고침. 원래 이벤트는 무효 표시'),('INVALIDATE_EVENT','이벤트 무효','Invalidate Event','잘못 들어온 이벤트를 판정 근거에서 뺌. 대상이 보존 이벤트일 때만'))
CODES['DELIVERY_FAILURE_REASON_CD'] = vals(('RECIPIENT_ABSENT','수령인 부재','Recipient Absent','재배송 예정일 안내 (DC-137 A)'),
   ('ADDRESS_UNCLEAR','주소 확인 필요','Address Unclear','운송장 예외 수동 처리(배송지 확인 필요)로 올림'),('ACCESS_UNAVAILABLE','출입 불가','Access Unavailable','공동현관 출입 방법 확인'),
   ('RECIPIENT_REFUSED','수령 거절','Recipient Refused','반송으로 이어질 수 있음'),('OTHER','기타','Other',''))
CODES['PICKUP_FAILURE_REASON_CD'] = CODES['LAST_PICKUP_FAILURE_REASON_CD']  # 회수 추적 이벤트 실패 사유: 회수 접수 마지막 실패 사유 재사용 (DC-139 A)
REUSE = {'HOLD_RELEASE_REASON_CD': 'HOLD_RELEASE_REASON_CD (주문)', 'DELIVERY_PLACE_CD': 'DELIVERY_PLACE (회원)', 'LAST_CANCEL_REASON_CD': 'SHIPMENT_REQUEST_CANCEL_REASON_CD (배송)', 'PICKUP_PLACE_CD': 'DELIVERY_PLACE (회원)', 'REMOTE_AREA_CD': 'REMOTE_AREA (주문)', 'BOX_SIZE_CD': 'BOX_SIZE (상품)', 'PREVIOUS_WAYBILL_STATUS_CD': 'SHIPMENT_WAYBILL_STATUS_CD (배송)', 'WAYBILL_STATUS_CD': 'SHIPMENT_WAYBILL_STATUS_CD (배송)', 'RECEIPT_METHOD_CD': 'DELIVERY_HANDOVER_METHOD_CD (배송)', 'PREVIOUS_PICKUP_WAYBILL_STATUS_CD': 'PICKUP_WAYBILL_STATUS_CD (배송)', 'PICKUP_FAILURE_REASON_CD': 'LAST_PICKUP_FAILURE_REASON_CD (배송)'}
REUSE_NO_ROWS = {}
# 같은 이름의 코드 컬럼이 다른 테이블에 다시 나오면 두 번째부터 값 행을 접고 참조 행을 두던 것(결제 PYC-86 A)을 2026-12-05 사용자 지시 "2-3 처럼 같은 컬럼의 값 목록은 원래 코드값을 다시 넣어줘."로 펼친다 (결제 PYC-137 B, 재고와 같음, 지시 규칙 4).
# 두 번째부터는 설명 끝에 처음 나온 컬럼과 "값 목록 CK를 함께 고친다"를 render.py가 붙인다.
SAME_NAME_FOLD = False

# 공통코드에 둘 정책값 (컬럼이 아니라 `SYS_CODE` 값·`ATTR`)
POLICY = [
 ('택배사 상태 코드 대응', '택배사 원래 코드를 값으로 두고 `ATTR1`에 우리 운송장 상태 코드를 적는다. 택배사가 늘면 그룹을 하나 더 만든다 (코드 그룹 `ATTR` 그대로, 공통 CM-29 A, DC-199 A)', 'T-2 B'),
 ('도착 보장 약정 조건', '`DELIVERY_SERVICE_TYPE_CD = GUARANTEED_ARRIVAL`의 `ATTR1` 주문 마감 시각, `ATTR2` 약정 일수, `ATTR3` 보상 방식 (코드 그룹 `ATTR` 그대로, 공통 CM-29 A, DC-199 A)', 'DC-4 A'),
 ('고객 도서산간 추가 배송비', '`REMOTE_AREA_CD` 값(제주, 도서산간)의 `ATTR`에 금액. 주문은 주문 때 금액을 복사한다 (주문 `REMOTE_AREA_DELIVERY_FEE_AMT`) (코드 그룹 `ATTR` 그대로, 공통 CM-29 A, DC-199 A)', 'DC-18 B'),
 ('신고 가액 기준 금액', '이 금액을 넘는 박스만 신고 가액을 채운다 (지금 50만 원) · 키 `DELIVERY_POLICY.DECLARED_VALUE_THRESHOLD` (DC-199 A)', 'DC-10 B'),
 ('회수 재접수 한도', '넘으면 회수 요청 예외 수동 처리 (`PICKUP_RETRY_LIMIT_EXCEEDED`) · 키 `DELIVERY_POLICY.PICKUP_RETRY_MAX` (DC-199 A)', 'DC-22 A, DC-93 A'),
 ('출고 마감 시각', '이 시각까지 결제된 주문을 당일 출고 대상으로 본다 · 키 `DELIVERY_POLICY.SHIP_CUTOFF_TIME` (DC-199 A)', '세부 1-10'),
 ('비주문 유형별 비용 계정', '`NON_ORDER_TYPE_CD` 값의 `ATTR1`에 정산 전기 계정: 협찬 `ADVERTISING_EXPENSE`, 임직원 샘플 `SAMPLE_EXPENSE`, 보상품 `CUSTOMER_COMPENSATION`, 기타 `FREIGHT_EXPENSE`. 출고 운임과 물건값(원가)에 같은 계정을 쓴다. 계정 번호는 [확인 필요: 회계] (코드 그룹 `ATTR` 그대로)', 'DC-206 A, 정산 WC-32 A'),
 ('원인별 내부 목표 영업일 수', '`SHIPMENT_REQUEST_REASON_CD` 값(주문 제외)의 `ATTR1`. 요청일에 더해 `INTERNAL_SHIP_TARGET_DT`를 계산한다. 회수는 `PICKUP_REASON_CD`의 `ATTR1`로 `INTERNAL_PICKUP_TARGET_DT` (코드 그룹 `ATTR` 그대로, 공통 CM-29 A, DC-199 A)', 'DC-54 A'),
 ('출고 기한 임박 시간, 추적 멈춤 시간', '예외 수동 처리 사유를 켜는 기준 · 키 `DELIVERY_POLICY.SHIP_DUE_APPROACHING_HOURS`·`DELIVERY_POLICY.TRACKING_STALLED_HOURS`, 출발 대기·취소 확인 정체는 `DELIVERY_POLICY.DISPATCH_STALLED_HOURS`·`DELIVERY_POLICY.DISPATCH_CANCEL_STALLED_HOURS` (DC-199 A)', 'DC-25 A, 세부 4-10'),
 ('연동 로그 보관 개월', '12개월 (결제와 같음) · 키 `DELIVERY_POLICY.COURIER_LOG_RETENTION` (DC-199 A)', 'DC-19 A'),
 ('송장번호 이름 잠금 대기 시간', '`GET_LOCK` 대기 초. 이 안에 잠금을 얻지 못하면 송장 등록을 실패로 돌려 재시도 또는 연동 예외 · 키 `DELIVERY_POLICY.WAYBILL_LOCK_WAIT_SECONDS` (DC-199 A)', 'DC-158 A'),
 ('배송 사고 기한 감시 일수', '감시 작업 `DLV_ACCIDENT_DEADLINE_MONITOR`(2차)가 알리는 기준: 통지 기한 D-3, 보완 기한 D-2, 책임 소멸일 D-30 ([예]) · 키 `DELIVERY_POLICY.ACCIDENT_NOTICE_ALERT_DAYS`·`ACCIDENT_SUPPLEMENT_ALERT_DAYS`·`ACCIDENT_LIABILITY_ALERT_DAYS` (공통코드 CM-39 A)', 'DC-221 A'),
]

CONFIRMED_GROUPS = {('DLV_SHIPMENT_REQUEST', '식별'), ('DLV_SHIPMENT_REQUEST', '상태')}
CONFIRMED_TABLES = set()
# 1차 확정 체크(`P1_CONFIRMED`) 뒤 더한 값은 확정 칸을 비운다 (테이블, 컬럼, 값). 사용자가 확정하라고 하면 뺀다.
UNCONFIRMED_VALS = {('DLV_SHIPMENT_REQUEST', 'SHIPMENT_REQUEST_REASON_CD', 'FREEBIE_FOLLOW_UP'), ('DLV_SHIPMENT_REQUEST_ITEM', 'SHIPMENT_REQUEST_REASON_CD', 'FREEBIE_FOLLOW_UP'), ('DLV_SHIPMENT_STATUS_HIST', 'STATUS_CHANGE_REASON_CD', 'WAREHOUSE_WORK_CANCELED'), ('DLV_SHIPMENT_STATUS_HIST', 'STATUS_CHANGE_REASON_CD', 'DISPATCH_VOIDED')}  # DC-184 A 새 값, DC-185 A 뜻 넓힘 (2026-12-05 DC-179 A로 INSPECTION_SHORTAGE 확정, 전 값은 git 이력)
P1_UNCONFIRMED_X = {'DC-196 A', 'DC-204 A', 'DC-227 A', 'DC-234 A'}  # DC-196 A (2026-12-07) 관리자 FK 인덱스 (2026-12-05 DC-180 A로 DC-175 A 행 확정, 전 값은 git 이력)
P1_UNCONFIRMED_COLS = {('DLV_SHIPMENT_REQUEST', 'NON_ORDER_RECIPIENT_JSON_ENC'),  # DC-234 A (2026-12-19)
                       ('DLV_SHIPMENT_WAYBILL', 'COURIER_CUSTOMER_CD'), ('DLV_SHIPMENT_WAYBILL', 'SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD'),  # DC-203 A (2026-12-08) 길이 30 → 40
                      
                       ('DLV_SHIPMENT_WAYBILL', 'MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID'), ('DLV_SHIPMENT_WAYBILL', 'PACK_VERIFIED_BY_ADMIN_USER_ID'), ('DLV_SHIPMENT_WAYBILL_ITEM', 'SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID'), ('DLV_SHIPMENT_WAYBILL_ITEM', 'COURIER_RETURNED_QTY_CONFIRMED_BY_ADMIN_USER_ID')}  # DC-196 A (2026-12-07) 관리자 FK  # DC-190 A (2026-12-05 DC-180 A로 BUNDLE_DELIVERY_YN, DC-181 A로 SHIPMENT_NO 확정, 전 값은 git 이력)
# 확정 그룹 안에서 DC-84 재확인 B~DC-93 A(2026-12-03)로 값 목록·FK 대상·CK가 바뀐 컬럼. 값 행까지 확정 칸을 비운다 (DC-91 A 반영: 다시 확정할 때 묻는다).
UNCONFIRMED_COLS = {('DLV_SHIPMENT_REQUEST', c) for c in ('SHIPMENT_REQUEST_REASON_CD', 'CLAIM_ID', 'PRECEDING_PICKUP_REQUEST_ID', 'SHIPMENT_REQUEST_STATUS_CD', 'REQUEST_COMPLETED_AT', 'WAREHOUSE_RELEASED_AT', 'INTERNAL_SHIP_TARGET_DT')}
# 택배사에서 오는 값 (API 응답·웹훅·운임 계약). 정의서에서 번호를 굵게 표시한다 (결제 `PG_SOURCED`와 같은 방식).
EXTERNAL_SOURCED = {(t, c) for t, cs in [
 ('DLV_SHIPMENT_WAYBILL', 'TRACKING_NO STATUS_EVENT_OCCURRED_AT DELIVERED_AT DELIVERY_HANDOVER_METHOD_CD DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL DELIVERY_EVIDENCE_LOCATION_NM PICKED_UP_AT OUT_FOR_DELIVERY_AT'),
 ('DLV_SHIPMENT_TRACKING_EVENT', 'COURIER_EVENT_CD EVENT_OCCURRED_AT LOCATION_NM'),
 ('DLV_PICKUP_WAYBILL', 'TRACKING_NO STATUS_EVENT_OCCURRED_AT DELIVERED_AT DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL PICKED_UP_AT'),
 ('DLV_PICKUP_TRACKING_EVENT', 'COURIER_EVENT_CD EVENT_OCCURRED_AT LOCATION_NM'),
 ('DLV_COURIER_RATE', 'BASE_FREIGHT_AMT SURCHARGE_FREIGHT_AMT APPLY_START_DT APPLY_END_DT'),
 ('DLV_COURIER_INTERFACE_LOG', 'COURIER_RESULT_CD COURIER_RESULT_MESSAGE_CN HTTP_STATUS_VAL'),
] for c in cs.split()}

CONFIRM = [
 ('테이블 이름', '19개 모두 후보. 다른 도메인처럼 이름 결정 질문을 거쳐 확정한다. 회수 8개는 `DLV_PICKUP_*` (DC-87 A).', '전체'),
 ('송장번호 재사용', '택배사가 보존 기간(5년) 안에 송장번호를 다시 쓰지 않는지 (3-9 C). 다시 쓰면 단독 UK를 바꿔야 한다 (선행 13). 출고·회수 운송장 사이 중복은 애플리케이션 검사 + 매일 배치 (DC-88 A).', '`DLV_SHIPMENT_WAYBILL.TRACKING_NO`, `DLV_PICKUP_WAYBILL.TRACKING_NO` · 택배사 계약'),
 ('송장 API 발번', '택배사가 API 발번을 주는지 (T-6 A). 번호 대역만 주면 대역 테이블이 필요하다.', '택배사 계약'),
 ('택배사 이벤트 ID', '추적 이벤트에 택배사 이벤트 ID가 있으면 UK를 이벤트 ID로 바꾼다 (DC-13 B).', '`DLV_SHIPMENT_TRACKING_EVENT` · 택배사 API'),
 ('신고 가액 할증', '신고 가액 구간별 할증이 있는지와 기준 금액 (DC-10 B).', '`DLV_SHIPMENT_WAYBILL.DECLARED_VALUE_AMT` · 택배사 계약'),
 ('웹훅 서명', '택배사가 추적 웹훅에 서명을 주는지.', '`DLV_COURIER_INTERFACE_LOG` · 택배사 API'),
 ('시퀀스 CACHE [닫힘]', '[닫힘] MySQL `AUTO_INCREMENT`라 CACHE가 없다 (MY-1 A, 2026-12-03). 당시 제안: 고빈도(100): 출고 요청, 요청 상품, 출고, 운송장, 추적 이벤트(출고·회수), 상태 이력, 연동 로그. 나머지 20 (회수 요청·접수·운송장·상태 이력은 2026-12-03 제안).', '전체'),
 ('다른 도메인 FK [닫힘]', '비판매 품목 마스터는 2026-12-12 DC-204 A로 FK → `SCM_FREEBIE_ITEM`(창고, 2차)로 닫음. 창고는 1차 `SCM_WAREHOUSE`에 FK를 건다 (DC-66 A). 클레임·클레임 상품은 2026-12-06 DC-194 A로 `CLM_CLAIM`·`CLM_CLAIM_ITEM`(이름 후보) 값 참조로 닫음.', '`FREEBIE_ITEM_ID`'),
 ('회수 테이블의 2차 컬럼 상세', '회수 테이블 8개(2차)는 출고 쪽과 같은 모양으로 옮겨 만든 제안이다 (DC-85 A). 회수 운송장의 포장 확인·신고 가액, 회수 운송장 상품의 미수령 확정은 두지 않았다(검수는 클레임·재고). 2차 확정 검토 때 컬럼을 정한다.', '`DLV_PICKUP_*`'),
 ('택배 집화 가능 여부 [닫힘]', '2026-12-20 닫음: 시스템 영업일 달력에 컬럼이 있고 도착 예정일 계산이 쓴다. 원래 내용: '
  '시스템 영업일 달력 `SYS_BUSINESS_CALENDAR.COURIER_PICKUP_YN`이 N인 날을 건너뛴다 (DC-26 A, 시스템 SY-21 A, DC-198 A).', '도착 예정일 계산'),
 ('택배사 사고 처리 계약', '택배사 사고 접수 번호 형식과 재사용 여부(UK를 걸지), 서류 보완 뒤 우선 배상 기한을 다시 세는지(22조 5항), 배상 지급 방식(입금·운임 상계) (DC-207 A, DC-214 B, DC-217 A).', '`DLV_WAYBILL_ACCIDENT`, `DLV_PICKUP_WAYBILL_ACCIDENT` · 택배사 계약·법무'),
]

# 차수 (1차 범위 2026-11-28, 1차-9 B 2026-11-30. 정의서 차수 칸은 확정 칸 옆, 회원·상품·주문·결제·재고와 같은 형식). 차수 표시는 확정이 아니다.
# 1차 테이블 6개. 회수 테이블 8개는 2차 (DC-86 A). 1차-9 B로 운임표·택배사 연동 로그·도서산간 기준표·배송 추적 이벤트를 2차로 옮김. 배송 사고도 2차.
PHASE = {t: '1차' for t in ('DLV_SHIPMENT_REQUEST', 'DLV_SHIPMENT_REQUEST_ITEM', 'DLV_SHIPMENT', 'DLV_SHIPMENT_WAYBILL', 'DLV_SHIPMENT_WAYBILL_ITEM', 'DLV_SHIPMENT_STATUS_HIST')}
# 1차 테이블 안에서 부모가 2차 이후인 FK: 1차-6 A대로 컬럼과 CHECK는 1차, FK 제약은 부모를 만드는 차수.
# 운임표·도서산간 기준표 FK는 1차-9 B로 1차 흐름에서 늘 NULL이라(운임 4개 모두 NULL, 도서산간 주문은 막음) "1차 생성 (2차 사용, FK 2차)".
# 2026-12-04 사용자 지시 "1차 생성 (2차 사용)은 '1차' 라고 변경해줘.": 차수 칸의 "1차 생성 (2차 사용)"은 "1차", "1차 생성 (2차 사용, FK 2차)"는 "1차 (FK 2차)"로 적는다. 2차에 쓰기 시작한다는 사정은 각 결정 기록(DC-n)에 남아 있다. 키는 그대로 두어 어느 컬럼이었는지 남긴다.
# 2026-12-05 사용자 지시 "(FK 2차)조 삭제": "1차 (FK 2차)" 6개도 "1차"로 적는다. FK 제약을 부모 테이블(2차)을 만들 때 거는 것(1차-6 A)은 그대로이고 정의서 검토 방법 상자에 적는다.
# 창고 FK는 `SCM_WAREHOUSE`가 1차라 FK도 1차다 (DC-66 A). 사은품 품목 FK는 부모가 2차라 FK 제약 2차다 (DC-204 A, 1차-6 A). 1차 테이블 안에서 2차에만 쓰는 나머지 컬럼은 확정 검토 때 정한다 (진행메모 1차-9 B 후속).
PHASE_COL = {('DLV_SHIPMENT_STATUS_HIST', 'SOURCE_TRACKING_EVENT_ID'): '1차', ('DLV_SHIPMENT_STATUS_HIST', 'SOURCE_ORDER_RECORD_ID'): '1차', ('DLV_SHIPMENT_STATUS_HIST', 'SOURCE_WAYBILL_ACCIDENT_ID'): '1차', ('DLV_SHIPMENT_WAYBILL', 'DELIVERY_EVIDENCE_PROOF_REF_VAL'): '1차', ('DLV_SHIPMENT_REQUEST', 'SOURCE_WAYBILL_ACCIDENT_ID'): '1차',
             ('DLV_SHIPMENT_REQUEST', 'PRECEDING_PICKUP_REQUEST_ID'): '1차',  # DC-92 A
             ('DLV_SHIPMENT', 'REMOTE_AREA_POSTCODE_ID'): '1차',
             ('DLV_SHIPMENT_WAYBILL', 'COURIER_RATE_ID'): '1차',
             ('DLV_SHIPMENT_WAYBILL_ITEM', 'WAYBILL_ACCIDENT_ID'): '1차',  # DC-105 A
             ('DLV_SHIPMENT_WAYBILL_ITEM', 'COURIER_RETURNED_QTY'): '1차', ('DLV_SHIPMENT_WAYBILL_ITEM', 'COURIER_RETURNED_QTY_STATUS_CD'): '1차', ('DLV_SHIPMENT_WAYBILL_ITEM', 'COURIER_RETURNED_QTY_CONFIRMED_AT'): '1차',
             ('DLV_SHIPMENT_WAYBILL_ITEM', 'COURIER_RETURNED_QTY_CONFIRMED_BY_ADMIN_USER_ID'): '1차', ('DLV_SHIPMENT_WAYBILL_ITEM', 'COURIER_RETURN_ALLOCATION_BASIS_CD'): '1차'}  # DC-104 A
# 공통 명명 정책 (2026-12-21 승인 목록 NS-96~NS-109): 컬럼 이름에서 `_CD`를 뺀 것과 다른 그룹 코드
GROUP_NAME = {'NON_ORDER_TYPE_CD': 'NON_ORDER_SHIPMENT_TYPE', 'REQUEST_MANUAL_CHECK_REASON_CD': 'SHIPMENT_REQUEST_MANUAL_CHECK_REASON',
              'TARGET_TYPE_CD': 'SHIPMENT_REQUEST_ITEM_TARGET_TYPE', 'LAST_OUT_OF_STOCK_REASON_CD': 'SHIPMENT_OUT_OF_STOCK_REASON',
              'HISTORY_EVENT_TYPE_CD': 'SHIPMENT_HISTORY_EVENT_TYPE', 'STATUS_CHANGE_REASON_CD': 'SHIPMENT_STATUS_CHANGE_REASON',
              'STATUS_CORRECTION_TYPE_CD': 'SHIPMENT_STATUS_CORRECTION_TYPE'}
CODES_BY_TABLE, GROUP_BY_TABLE = {}, {}
# 2차 확정 13개 (DC-237 A~DC-266 A)는 phase2.py가 위 정의를 고쳐 만든다
import os as _os
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'phase2.py', 'exec'))
# 판매 후 환불 상세의 복합 FK가 가리킬 유일 키 (정산 WC-471 A). 다른 주문 상품의 배송을 잇지 못하게 한다. 첫 칸이 PK라 늘 유일하다
next(t for t in T if t['t'] == 'DLV_SHIPMENT_REQUEST_ITEM')['idx'].append('UK `UK_DLV_SHIPMENT_REQUEST_ITEM_ID_ORDER_ITEM_ID` (`SHIPMENT_REQUEST_ITEM_ID`, `ORDER_ITEM_ID`) (판매 후 환불 상세의 복합 FK 부모, WC-471 A)')
P2_SQL['DLV_SHIPMENT_REQUEST_ITEM', 'ix', next(t for t in T if t['t'] == 'DLV_SHIPMENT_REQUEST_ITEM')['idx'][-1]] = [('UK', 'UK_DLV_SHIPMENT_REQUEST_ITEM_ID_ORDER_ITEM_ID', 'SHIPMENT_REQUEST_ITEM_ID, ORDER_ITEM_ID')]
