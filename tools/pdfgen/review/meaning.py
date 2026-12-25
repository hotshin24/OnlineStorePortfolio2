# 도메인별 테이블·컬럼·코드 뜻 검토 (2026-12-18, bellashoes24 계정, 사용자 "각 도메인별 테이블과 컬럼, 코드를 검토하고 의미가 불분명한건 없는지 검토해봐.")
# 사용: python3 review/meaning.py <출력.html>  → wkpdf.swift <출력.html> docs/pdf/테이블_컬럼/검토/도메인_테이블컬럼코드_뜻검토.pdf landscape 12 12
# 20개 도메인 단일 출처(<도메인>/data.py, 회원은 cols/data.py + order.py)를 ddl/model.py 로더로 읽는다.
# 1~3장(높음·중간)은 사람이 판단한 결과를 FINDINGS·SYNONYMS에 적은 것이고, 부록은 규칙으로 다시 센다. 결정은 사용자가 한다(여기 "고칠 안"은 제안).
import sys, os, re, html, collections
H = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(H, 'ddl')); sys.path.insert(0, os.path.join(H, 'util'))
import model as M
import phase_plan as PP

DOMS = [('cols', '회원'), ('prd', '상품'), ('ord', '주문'), ('pay', '결제'), ('inv', '재고'), ('dlv', '배송'),
        ('common', '공통코드'), ('adm', '관리자'), ('sys', '시스템'), ('bat', '배치'), ('ntf', '알림'), ('stat', '통계'),
        ('prm', '프로모션'), ('dsp', '전시'), ('rvw', '리뷰'), ('clm', '클레임'), ('cs', '고객센터'),
        ('wms', '창고'), ('stl', '정산'), ('sou', '생산·소싱')]
BUNDLE = {'common': '운영 기반', 'adm': '운영 기반', 'sys': '운영 기반', 'bat': '운영 기반', 'ntf': '운영 기반', 'stat': '운영 기반',
          'prm': '마케팅·전시', 'dsp': '마케팅·전시', 'rvw': '마케팅·전시', 'clm': '고객 지원', 'cs': '고객 지원',
          'wms': '공급·정산', 'stl': '공급·정산', 'sou': '공급·정산'}

D = {}
for f, ko in DOMS:
    m = M._load(f)
    ph = M._load('cols', 'order.py').PHASE if f == 'cols' else getattr(m, 'PHASE', {})
    D[f] = dict(ko=ko, T=[dict(t=t['t'], ko=t['ko'], desc=t.get('desc', ''), cols=M.biz_cols(t),
                               ph='1차' if str(ph.get(t['t'], '')).startswith('1차') else PP.PLAN.get(t['t'], '?')) for t in m.T],
                C=getattr(m, 'CODES', {}) or {})
COLS = {(t['t'], c[0]): (f, t, c) for f, d in D.items() for t in d['T'] for c in t['cols']}
TPH = {t['t']: t['ph'] for d in D.values() for t in d['T']}


def col(t, c):
    """사람이 판단한 칸이 지금 단일 출처에 그대로 있는지 확인하고 (도메인, 한글명, 설명)을 돌려준다."""
    assert (t, c) in COLS, f'단일 출처에 없음: {t}.{c}'
    f, tt, cc = COLS[(t, c)]
    return D[f]['ko'], cc[1], cc[7]


# ---------------------------------------------------------------- 1장: 높음 (뜻을 잘못 읽을 수 있음)
# (번호, 제목, [(테이블, 컬럼)], 왜 헷갈리나, 고칠 안 A, 고칠 안 B)
FINDINGS = [
 ('H-1', '영문 WITHDRAW 한 단어가 네 가지 뜻',
  [('MBR_MEMBER', 'WITHDRAWN_AT'), ('MBR_MEMBER', 'WITHDRAWAL_REASON_CD'), ('CLM_CLAIM', 'WITHDRAWN_AT'), ('CLM_CLAIM', 'WITHDRAWAL_REASON_CD'),
   ('PRD_PRICE_HIST', 'WITHDRAWN_AT'), ('PRD_STYLE_SALE_DETAIL', 'WITHDRAWAL_RESTRICTION_CD'), ('PAY_DEPOSIT_WITHDRAWAL_REQUEST', 'WITHDRAWAL_AMT')],
  '같은 물리명 `WITHDRAWN_AT`·`WITHDRAWAL_REASON_CD`가 회원에서는 탈퇴 확정, 클레임·가격·전시에서는 요청 철회를 뜻한다. '
  '여기에 청약철회(`WITHDRAWAL_RESTRICTION_CD`)와 예치금 출금(`WITHDRAWAL_*`)까지 같은 단어를 쓴다. '
  '물리명만 보고 쿼리나 화면 문구를 만들면 "탈퇴"와 "철회"를 섞기 쉽다(예: 회원 `WITHDRAWN_AT`을 "철회 일시"로 읽음).',
  '뜻마다 단어를 나눠 용어집에 고정한다: 탈퇴 `WITHDRAW`(회원만), 요청 철회 `REVOKE`/`CANCEL_REQUEST`, 청약철회 `CONSUMER_WITHDRAWAL`, 출금 `PAYOUT`. 이름을 바꾸는 것은 1차 테이블(회원, 가격 이력, 판매 상세)이 V 파일·백엔드까지 바뀐다.',
  '물리명은 그대로 두고, 한글 논리명과 DB 용어집에 "WITHDRAW는 네 뜻, 테이블로 가른다"를 적는다(바꿀 것 적음).'),
 ('H-2', '논리명 "컬러 식별 번호"가 두 개념을 가리킴',
  [('PRD_STYLE_MEDIA', 'STYLE_COLOR_ID'), ('PRD_DISPLAY_CONTENT_HIST', 'STYLE_COLOR_ID'), ('PRD_SALES_DAILY_STAT', 'STYLE_COLOR_ID')],
  '이 세 칸은 스타일 컬러(`PRD_STYLE_COLOR.STYLE_COLOR_ID`, 스타일마다 1행)를 가리키는데, 한글 논리명이 컬러 마스터 `PRD_COLOR.COLOR_ID`(브랜드 공통 색)와 같은 "컬러 식별 번호"다. '
  '정의서·화면·엑셀에서 한글 이름만 보면 컬러 마스터 FK로 읽힌다.',
  '한글 논리명만 "스타일 컬러 식별 번호"로 고친다(물리명·DDL 그대로, COMMENT만 바뀜).',
  '그대로 두고 설명 첫 문장에 "스타일 컬러 행"을 적는다.'),
 ('H-3', '같은 물리명인데 계산 방식이나 부호가 다름',
  [('SCM_MATERIAL_STOCK', 'AVERAGE_UNIT_COST_AMT'), ('SCM_SETTLEMENT_ITEM_MONTHLY_COST', 'AVERAGE_UNIT_COST_AMT'),
   ('SCM_SETTLEMENT_MONTHLY_REVENUE', 'RETURN_REVENUE_AMT'), ('SCM_SETTLEMENT_AFFILIATE_PAYOUT', 'RETURN_REVENUE_AMT')],
  '`AVERAGE_UNIT_COST_AMT`는 자재 현재고에서는 이동평균, 품목 월 원가에서는 월 총평균이다. '
  '`RETURN_REVENUE_AMT`는 월 매출 집계에서는 0 이하(음수), 제휴 지급 대장에서는 같은 금액을 양수로 적는다. 두 테이블을 이어 붙이는 리포트에서 부호를 잘못 더하기 쉽다.',
  '물리명에 방식·부호를 드러낸다: `MOVING_AVERAGE_UNIT_COST_AMT` / `MONTHLY_AVERAGE_UNIT_COST_AMT`, 지급 대장은 `RETURN_DEDUCTION_AMT`(양수). 모두 4차 테이블이라 DDL 영향 없음.',
  '물리명은 그대로 두고 한글 논리명에 "(이동평균)"·"(월 총평균)"·"(0 이하)"·"(양수)"를 붙인다.'),
 ('H-4', '"만료 일시"·"게시 시작 일시"가 예정 시각과 실제 시각에 함께 쓰임',
  [('PAY_PAYMENT', 'EXPIRED_AT'), ('PRM_MEMBER_COUPON', 'EXPIRES_AT'), ('PRM_NOTICE', 'POST_START_AT'), ('PRM_DISPLAY_PUBLISH_HIST', 'PUBLISH_START_AT')],
  '결제 `EXPIRED_AT`(만료된 시각, 설명 없음)과 회원 쿠폰 `EXPIRES_AT`(만료될 시각)이 같은 논리명 "만료 일시"다. '
  '공지 `POST_START_AT`은 공개 배치가 이 시각에 공개하는 예정 시각, 게시 버전 이력 `PUBLISH_START_AT`은 실제로 보이기 시작한 시각인데 둘 다 "게시 시작 일시"다. '
  '결제 행은 1차라 지금 설명 칸이 비어 있는 것이 먼저 문제다.',
  '논리명에 예정·실제를 붙인다: "만료된 일시"·"만료 예정 일시", "게시 예정 시작 일시"·"실제 게시 시작 일시". 결제 `EXPIRED_AT`에 설명(어떤 상태로 바뀐 시각인지)을 채운다.',
  '물리명 규칙으로 가른다(과거 `…ED_AT`, 예정 `…_SCHEDULED_AT`). 공지·쿠폰은 2·3차라 지금 바꿔도 DDL 영향이 없다.'),
 ('H-5', '비율 칸의 단위(퍼센트인지 0~1 비율인지)가 드러나지 않음',
  [('SCM_SETTLEMENT_PG_TRANSACTION', 'APPLIED_INTEREST_FREE_RT'), ('SCM_SETTLEMENT_AFFILIATE', 'NEXT_COMMISSION_RT'),
   ('SCM_SETTLEMENT_AFFILIATE_PAYOUT', 'COMMISSION_RT'), ('SCM_SETTLEMENT_AFFILIATE_PAYOUT', 'INCOME_TAX_RT'), ('SCM_SUPPLIER_PAYMENT', 'LATE_INTEREST_RT')],
  '대부분의 `_RT`는 "퍼센트" 또는 "(%)"를 논리명이나 설명에 적었는데 이 다섯 칸은 없다. '
  '특히 무이자 분담률은 예시가 `1.000`이라 1%인지 100%(전액 분담)인지 알 수 없다. 공통 결정(CM-31 A)은 "비율 정책값은 퍼센트 숫자"인데 컬럼에는 같은 규칙이 적혀 있지 않다.',
  '규칙을 "모든 `_RT`는 퍼센트 숫자(30% = 30)"로 지시 규칙·용어집에 적고, 이 다섯 칸 논리명에 "(%)"를 붙인다. 무이자 분담률은 예시를 "100.000 = 전액 분담"처럼 고친다.',
  '0~1 비율로 쓰는 칸(예: 이미지 크롭 기준 위치 `FOCAL_X_RT`·`FOCAL_Y_RT`가 그런지 확인 필요)만 물리명을 `_RATIO`로 가르고, 나머지 `_RT`는 퍼센트로 둔다.'),
 ('H-6', '물리명과 한글명이 가리키는 범위가 다름',
  [('CLM_CLAIM_ITEM', 'WITHDRAWAL_BASE_AT'), ('CLM_CLAIM_ITEM', 'WITHDRAWAL_BASIS_CD')],
  '물리명은 "청약철회(WITHDRAWAL) 기산·근거"인데, 한글명과 값은 단순 변심 7일 말고도 표시·광고와 다름 3개월·30일, 품질보증 1년, 출고 전 취소까지 담는 "신청 기한" 전체다. '
  '물리명만 보면 청약철회만 다루는 칸으로 읽힌다(H-1의 WITHDRAW와도 겹침).',
  '물리명을 `CLAIM_DEADLINE_BASE_AT`·`CLAIM_DEADLINE_BASIS_CD`로 바꾼다(2차 테이블이라 지금 DDL 영향 없음).',
  '물리명은 두고 한글명을 "신청 기한(청약철회 포함) 기산 일시"로 고친다.'),
 ('H-7', '값 목록도 설명도 없는 코드 칸',
  [('MBR_ADVERTISING_PLATFORM_SHARE_HIST', 'SEGMENT_CD')],
  '"제공한 마케팅 세그먼트 코드"는 설명이 비어 있고, 어느 도메인에도 세그먼트 값 목록(공통코드 그룹)이 없다. UK 구성 칸이라 값이 정해지지 않으면 중복 판정 기준도 정해지지 않는다(회원 25-4는 마케팅 도메인으로 넘김).',
  '3차 마케팅 설계 때 세그먼트 마스터(또는 공통코드 그룹)를 정할 때까지 설명에 "값 목록 [미정], 3차 마케팅에서 정함"을 적는다.',
  '세그먼트를 코드가 아닌 자유 문자열 키(`SEGMENT_KEY_VAL`)로 바꾼다.'),
]

# ---------------------------------------------------------------- 2장: 중간 (같은 뜻인데 물리명이 다름)
# (묶음, 한글명, [(물리명, 도메인 폴더)], 메모)
SYNONYMS = [
 ('수량', '취소 수량', [('CANCELED_QTY', 'ord·dlv·sou'), ('CANCEL_QTY', 'prd')], '상품 판매 일 집계(1차)만 `CANCEL_QTY`.'),
 ('수량', '반품 수량', [('RETURNED_QTY', 'ord'), ('RETURN_QTY', 'prd·sou')], '주문 상품은 과거형, 판매 집계·업체 반품은 현재형.'),
 ('수량', '불량 수량', [('DEFECTIVE_QTY', 'inv·wms'), ('DEFECT_QTY', 'sou')], ''),
 ('수량', '결품 수량', [('OUT_OF_STOCK_QTY', 'dlv'), ('SHORTAGE_QTY', 'wms')], '배송은 공급 곤란 통지 대상, 창고 피킹 줄은 선반에 없던 수량이라 뜻도 조금 다름. 한글명도 나누는 편이 좋음.'),
 ('수량', '입고 수량', [('RECEIVED_QTY', 'inv'), ('RECEIPT_QTY', 'sou'), ('INBOUND_QTY', 'stl')], '같은 물리명 `RECEIVED_QTY`가 창고에서는 "받은 수량", 생산·소싱에서는 "수령 수량"으로도 쓰임.'),
 ('기간', '적용 시작·종료 일시', [('APPLY_START_AT·APPLY_END_AT', 'prd·wms'), ('EFFECTIVE_START_AT·EFFECTIVE_END_AT', 'pay')], '결제 PG 설정만 `EFFECTIVE_`. 일자 칸은 모두 `APPLY_START_DT`.'),
 ('기간', '만료 일시', [('EXPIRED_AT', 'pay'), ('EXPIRES_AT', 'prm·sys')], 'H-4 참조.'),
 ('금액', '도서산간 추가 배송비', [('REMOTE_AREA_DELIVERY_FEE_AMT', 'ord'), ('REMOTE_AREA_SHIPPING_FEE_AMT', 'clm')], '같은 돈인데 DELIVERY / SHIPPING.'),
 ('금액', '적용 법정대리인 월 구매 한도', [('GUARDIAN_MONTHLY_LIMIT_AMT', 'ord'), ('MINOR_MONTHLY_LIMIT_AMT', 'pay')], '주문은 법정대리인, 결제는 미성년 기준 이름.'),
 ('금액', '매출원가 (정산 안)', [('COST_AMT', 'stl 매출 원장·월 매출'), ('COST_OF_GOODS_SOLD_AMT', 'stl 품목 월 원가')], '같은 묶음 안에서 이름이 둘. `COST_AMT`는 생산·소싱 자재 원장에서 "원가 금액"으로도 쓰임.'),
 ('금액', '배분 운임 (정산 안)', [('FREIGHT_COST_AMT', 'stl 매출 원장·월 매출'), ('ALLOCATED_FREIGHT_AMT', 'stl 운임 배분')], ''),
 ('금액', '수수료 부가세 (정산 안)', [('FEE_VAT_AMT', 'stl PG 건별'), ('COMMISSION_VAT_AMT', 'stl 제휴 지급')], 'PG 수수료와 제휴 수수료라 뜻은 다름. 한글명에 "PG"·"제휴"를 붙이면 충분.'),
 ('비율', '적용 수수료율 (정산 안)', [('APPLIED_FEE_RT', 'stl PG 건별'), ('COMMISSION_RT', 'stl 제휴 지급')], '위와 같음.'),
 ('관리자 칸', '…관리자 식별 번호', [('…_ADMIN_ID', 'inv·prd 등 앞서 설계한 도메인'), ('…_ADMIN_USER_ID', 'stl·sou·prm 등'), ('…_BY_ADMIN_USER_ID', 'adm·rvw·clm'), ('APPROVER_ / APPROVED_ / APPROVAL_', '여럿')],
  '관리자 PK는 `ADMIN_USER_ID`(관리자 AD-1 A)인데 앞서 설계한 도메인의 FK는 `_ADMIN_ID`로 끝난다. 승인자도 `APPROVED_ADMIN_ID`·`APPROVED_ADMIN_USER_ID`·`APPROVED_BY_ADMIN_USER_ID`·`APPROVER_ADMIN_USER_ID`·`APPROVAL_ADMIN_USER_ID` 다섯 꼴. 2026-12-07 통합 뒤 넘김 정리는 설명만 FK로 고쳤고 이름은 그대로 둠.'),
 ('기록 칸', '변경 전·후 값', [('BEFORE_VALUE_JSON·AFTER_VALUE_JSON', 'adm·sys·ord'), ('BEFORE_JSON·AFTER_JSON', 'sou')], ''),
 ('기록 칸', '중복 수신 횟수', [('DUPLICATE_RECEIPT_CNT', 'pay'), ('DUPLICATE_RECEIVED_CNT', 'dlv')], ''),
 ('기록 칸', '할부 개월 수', [('INSTALLMENT_MONTHS_CNT', 'pay'), ('INSTALLMENT_MONTH_CNT', 'stl')], 'MONTHS / MONTH.'),
 ('기록 칸', '환불 계좌번호 암호문', [('REFUND_ACCOUNT_NUMBER_ENC', 'pay'), ('REFUND_ACCOUNT_NO_ENC', 'clm')], '회원 설정·결제는 NUMBER, 클레임은 NO.'),
 ('기록 칸', '환급 지연 일수', [('REFUND_DELAY_DAYS_CNT', 'pay'), ('DELAY_DAY_CNT', 'clm')], ''),
 ('기록 칸', '영상 썸네일 경로·재생 시간', [('VIDEO_THUMBNAIL_URL·VIDEO_PLAY_SECOND_VAL', 'prd'), ('VIDEO_THUMBNAIL_PATH_VAL·VIDEO_DURATION_SEC_CNT', 'rvw')], '같은 미디어 정보를 상품과 리뷰가 다른 이름·분류어로 둠. 재생 시간은 `_VAL`과 `_CNT`로 분류어도 다름.'),
 ('기록 칸', '가입 판매 채널 코드', [('JOIN_CHANNEL_CD', 'cols'), ('JOIN_SALES_CHANNEL_CD', 'stat')], '통계가 회원 칸을 집계하는데 이름이 다름.'),
 ('기록 칸', '계산 일시', [('CALCULATED_AT', 'stl'), ('COMPUTED_AT', 'dsp')], ''),
 ('기록 칸', '로트 번호', [('STOCK_LOT_NO', 'wms'), ('LOT_NO', 'sou')], '창고 로트와 생산 로트가 같은 번호인지 다른 번호인지도 설명에 없음.'),
]

# ---------------------------------------------------------------- 부록 규칙
GENERIC = re.compile(r'_(VAL|CN|JSON|DESC|CD|NO)$')


def appendix():
    empty, generic = collections.Counter(), []
    other = []
    noval = collections.Counter()
    for f, d in D.items():
        for t in d['T']:
            for c in t['cols']:
                pn, ko, en, ty, nl, df, ck, desc = c[:8]
                if desc.strip() or 'PK' in ck or 'FK' in ck: continue
                empty[f] += 1
                if GENERIC.search(pn): generic.append((d['ko'], t['t'], t['ph'], pn, ko, ck))
        for cn, vs in d['C'].items():
            for v in vs:
                if not str(v[3]).strip(): noval[f] += 1
                if v[0] in ('OTHER', 'ETC') and not str(v[3]).strip(): other.append((d['ko'], cn, v[0], v[1]))
    return empty, generic, other, noval


CSS = ('@page{size:A4 landscape;margin:12mm}body{font-family:"AppleGothic";font-size:9pt;line-height:1.45;color:#222}'
       'code{font-family:"Monaco";font-size:8pt;overflow-wrap:anywhere}h1{font-size:15pt;font-weight:400;margin:0 0 4px}h2{font-size:12pt;font-weight:400;color:#1f4e79;border-bottom:1px solid #1f4e79;margin:16px 0 6px}'
       'h3{font-size:10pt;font-weight:400;margin:10px 0 4px}.meta{color:#555;font-size:8pt;margin-bottom:6px}.box{border:1px solid #bbb;background:#f6f8fb;padding:6px 8px}'
       'table{border-collapse:collapse;width:100%;table-layout:fixed;margin:4px 0}th,td{border:1px solid #bbb;padding:2px 4px;vertical-align:top;overflow-wrap:anywhere}th{background:#eef2f7;font-weight:400}'
       'table.sum{width:auto}.hi{color:#b00020}.mid{color:#a65e00}.lo{color:#2d6a2d}.note{color:#444;font-size:8.5pt}tr{break-inside:avoid}')


def e(s): return html.escape(str(s))
def il(s):
    p = e(s).split('`'); return ''.join(f'<code>{x}</code>' if i % 2 else x for i, x in enumerate(p))


def build():
    ntab = sum(len(d['T']) for d in D.values())
    ncol = sum(len(t['cols']) for d in D.values() for t in d['T'])
    ncg = sum(len(d['C']) for d in D.values()); ncv = sum(len(v) for d in D.values() for v in d['C'].values())
    empty, generic, other, noval = appendix()
    b = ['<h1>도메인별 테이블·컬럼·코드 뜻 검토</h1>',
         f'<div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-18 · 20개 도메인(6개 도메인 + 운영 기반·마케팅·전시·고객 지원·공급·정산 묶음의 부) · '
         f'테이블 {ntab}개 · 업무 컬럼 {ncol:,}개 · 코드 컬럼 {ncg}개 · 코드 값 {ncv:,}개 · 생성기 <code>tools/pdfgen/review/meaning.py</code></div>',
         '<div class="box"><b>무엇을 봤나.</b> 각 도메인 단일 출처(<code>data.py</code>)의 테이블 이름, 업무 컬럼(물리명·한글 논리명·설명), 코드 값(코드·한글명·설명)을 읽고, '
         '이름이나 설명만으로는 뜻을 잘못 읽을 수 있는 곳을 찾았다. 공통 컬럼(시스템 6, 논리 삭제 3, 개인정보 보유 4)은 규칙 1로 정해져 있어 뺐다. '
         '규칙으로 후보를 뽑은 뒤(같은 물리명의 한글명 비교, 같은 한글명의 물리명 비교, 분류어와 타입, 비율 단위, 설명 빈 칸, "기타" 값) 한 건씩 원문을 읽어 판단했다. '
         '후보 가운데 테이블 문맥으로 뜻이 분명한 것(예: <code>USE_YN</code>이 테이블마다 "브랜드 사용 여부"·"태그 사용 여부"인 것, 괄호만 다른 이름)은 문제로 세지 않았다.<br>'
         '<b>무게.</b> <span class="hi">높음</span> 이름을 보고 다른 뜻으로 쿼리·화면을 만들 수 있음 · <span class="mid">중간</span> 같은 뜻을 다른 이름으로 불러 찾기·맞추기가 어려움 · '
         '<span class="lo">낮음</span> 설명이 비어 있지만 이름으로 대체로 짐작됨.<br>'
         '<b>고칠 안은 제안이다.</b> 고칠지와 어느 안으로 할지는 사용자가 정하고, 정하면 각 도메인 결정 번호로 남긴다. 1차 테이블의 물리명을 바꾸면 V 파일·백엔드·테스트 데이터가 함께 바뀐다(차수 칸 참고). 이 문서는 아무 원본도 고치지 않았다.</div>']
    # 요약
    b.append('<h2>요약</h2><table class="sum"><tr><th>무게</th><th>분류</th><th>건수</th><th>장</th></tr>'
             f'<tr><td><span class="hi">높음</span></td><td>이름·설명을 다른 뜻으로 읽을 수 있음</td><td>{len(FINDINGS)}건 (칸 {sum(len(x[2]) for x in FINDINGS)}개)</td><td>1장</td></tr>'
             f'<tr><td><span class="mid">중간</span></td><td>같은 뜻인데 물리명이 다름</td><td>{len(SYNONYMS)}건</td><td>2장</td></tr>'
             f'<tr><td><span class="lo">낮음</span></td><td>설명이 빈 업무 컬럼 (PK·FK 제외)</td><td>{sum(empty.values())}개, 그중 이름이 일반적인 분류어(<code>_VAL _CN _JSON _DESC _CD _NO</code>) {len(generic)}개</td><td>3장, 부록 A</td></tr>'
             f'<tr><td><span class="lo">낮음</span></td><td>"기타" 코드 값에 무엇이 들어가는지 설명 없음</td><td>{len(other)}개</td><td>3장, 부록 B</td></tr>'
             f'<tr><td><span class="lo">낮음</span></td><td>설명이 빈 코드 값</td><td>{sum(noval.values())}개</td><td>3장</td></tr></table>')
    pk = collections.defaultdict(set); suf = yn = 0
    SUF = {'_AT': 'DATETIME', '_DT': 'DATE', '_AMT': 'DECIMAL', '_YN': 'CHAR', '_QTY': 'INT', '_CNT': 'INT'}
    for d in D.values():
        for t in d['T']:
            for c in t['cols']:
                if not c[0].endswith('_ID'): pk[c[0]].add(c[1])
                suf += any(c[0].endswith(k) and not c[3].upper().startswith(v) for k, v in SUF.items())
                yn += c[0].endswith('_YN') and not c[1].endswith('여부')
    same = sum(1 for v in pk.values() if len(v) > 1)
    b.append(f'<p class="note">규칙 후보 가운데 문제로 세지 않은 것: 같은 물리명(<code>_ID</code> 제외)에 한글명이 다른 {same}개 가운데 1장에 든 것 말고는 테이블 문맥을 붙인 이름이라 뜻이 같다(예: <code>APPLY_START_DT</code> "등급 기준 적용 시작 일자"·"적용 시작일"). '
             f'분류어와 타입이 다른 {suf}개는 <code>_CNT</code>를 <code>BIGINT</code>로 둔 것처럼 같은 정수 계열이다. <code>_YN</code> 한글명이 "여부"로 끝나지 않은 {yn}개는 모두 "여부 (설명)" 꼴이다.</p>')
    # 1장
    b.append('<h2>1장. <span class="hi">높음</span> 뜻을 잘못 읽을 수 있는 이름</h2>')
    for no, title, cs, why, a, bb in FINDINGS:
        rows = ''.join(f'<tr><td>{e(col(t, c)[0])}</td><td><code>{e(t)}</code></td><td>{e(TPH[t])}</td><td><code>{e(c)}</code></td><td>{e(col(t, c)[1])}</td><td>{il(col(t, c)[2][:110]) or "<i>(설명 없음)</i>"}</td></tr>' for t, c in cs)
        b.append(f'<div class="fd"><h3>{no}. {e(title)}</h3><table><tr><th style="width:7%">도메인</th><th style="width:19%">테이블</th><th style="width:4%">차수</th><th style="width:17%">컬럼</th><th style="width:17%">한글 논리명</th><th>설명 (앞부분)</th></tr>{rows}</table>'
                 f'<p><b>왜 헷갈리나.</b> {il(why)}</p><p><b>고칠 안 A.</b> {il(a)}<br><b>고칠 안 B.</b> {il(bb)}</p></div>')
    # 2장
    b.append('<h2>2장. <span class="mid">중간</span> 같은 뜻인데 물리명이 다름</h2>'
             '<p class="note">한글 논리명이 같거나 같은 대상을 가리키는데 물리명이 다른 경우다. 지시 규칙 3(분류어 23개, 풀 영단어)은 지켰지만 단어 고르기가 도메인마다 달랐다. '
             '고칠 때는 용어집에 대표 이름을 정하고, 2차 이후 테이블부터 맞추면 DDL 영향이 없다. 1차 테이블에 든 이름(취소 수량의 상품 판매 일 집계, 관리자 칸의 재고·상품 등)은 V 파일까지 바뀐다.</p>'
             '<table><tr><th style="width:7%">묶음</th><th style="width:16%">한글 논리명</th><th style="width:40%">물리명 (쓰는 곳)</th><th>메모</th></tr>')
    for g, ko, pns, memo in SYNONYMS:
        b.append(f'<tr><td>{e(g)}</td><td>{e(ko)}</td><td>{"<br>".join(f"<code>{e(p)}</code> ({e(w)})" for p, w in pns)}</td><td>{il(memo)}</td></tr>')
    b.append('</table>')
    # 3장
    b.append('<h2>3장. <span class="lo">낮음</span> 설명이 비어 있는 칸과 값</h2>'
             '<p>설명이 빈 업무 컬럼(PK·FK 제외) 도메인별 개수: ' + ', '.join(f'{D[f]["ko"]} {n}' for f, n in empty.most_common()) + '. '
             '대부분은 한글 논리명으로 뜻이 드러난다(예: <code>PASSWORD_CHANGED_AT</code> "로그인 비밀번호 최종 변경 일시"). '
             '이름이 일반적인 분류어로 끝나 값의 출처·형식을 설명에 적는 편이 좋은 칸은 부록 A에 모았다. 특히 확인할 것:</p><ul>'
             '<li><code>MBR_MEMBER_SETTING.BOTTOM_SIZE_ADJUSTMENT_VAL</code>(2차): 같은 꼴의 상의 칸은 "예: -1 = 한 사이즈 작게"가 있는데 하의 칸은 설명이 비어 있다. <code>USUAL_BOTTOM_SIZE_CD</code>도 같다.</li>'
             '<li>PG·택배사·업체가 준 원래 값(<code>PG_RESULT_CD</code>, <code>PG_AUTH_RESULT_VAL</code>, <code>COURIER_RESULT_CD</code> 등): 논리명의 "(원래 값)"으로 우리 공통코드가 아님은 드러나지만, 어느 업체 응답 필드인지 설명이 비어 있다.</li>'
             '<li>생산·소싱 색차 칸(<code>MEASURED_L_VAL</code>, <code>DELTA_E00_VAL</code> 등): 단위·소수 자릿수가 설명에 없다(Lab 값과 ΔE00 기준은 정책명세에 있음).</li>'
             '<li>메모 칸(<code>MEMO_CN</code> 등 8곳): 무엇을 적는 칸인지와 개인정보를 적지 말라는 문장이 있는 곳(외부 업체·배송 사고)과 없는 곳이 섞여 있다.</li></ul>'
             f'<p>"기타"(<code>OTHER</code>) 코드 값 {len(other)}개는 설명이 비어 있다(부록 B). 대부분 같은 테이블에 상세 사유 칸이 있어 뜻은 통하지만, "기타면 상세 필수"인지는 값 설명이 아니라 CHECK 문장에만 있다. '
             '설명이 빈 코드 값 도메인별 개수: ' + ', '.join(f'{D[f]["ko"]} {n}' for f, n in noval.most_common()) + '. 값 한글명으로 뜻이 드러나는 것(예: 판매 채널 <code>PC</code>)이 대부분이다.</p>')
    # 부록 A
    b.append(f'<h2>부록 A. 설명이 빈 칸 가운데 이름이 일반적인 분류어로 끝나는 칸 ({len(generic)}개)</h2><table><tr><th style="width:8%">도메인</th><th style="width:24%">테이블</th><th style="width:4%">차수</th><th style="width:24%">컬럼</th><th style="width:25%">한글 논리명</th><th>제약</th></tr>')
    for dko, t, ph, pn, ko, ck in generic:
        b.append(f'<tr><td>{e(dko)}</td><td><code>{e(t)}</code></td><td>{e(ph)}</td><td><code>{e(pn)}</code></td><td>{e(ko)}</td><td>{e(ck[:40])}</td></tr>')
    b.append('</table>')
    b.append(f'<h2>부록 B. 설명이 빈 "기타" 코드 값 ({len(other)}개)</h2><table><tr><th style="width:12%">도메인</th><th style="width:40%">코드 컬럼</th><th style="width:12%">값</th><th>한글명</th></tr>')
    for dko, cn, cd, ko in other:
        b.append(f'<tr><td>{e(dko)}</td><td><code>{e(cn)}</code></td><td><code>{e(cd)}</code></td><td>{e(ko)}</td></tr>')
    b.append('</table>')
    return f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>도메인별 테이블·컬럼·코드 뜻 검토</title><style>{CSS}</style></head><body>' + ''.join(b) + '</body></html>'


if __name__ == '__main__':
    open(sys.argv[1], 'w', encoding='utf-8').write(build())
    print('ok')
