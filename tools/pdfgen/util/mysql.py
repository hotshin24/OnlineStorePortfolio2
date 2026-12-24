# Oracle 21c → MySQL 8.4 LTS 공통 변환 규칙 (DB 전환 결정 MY-1~MY-14, 2026-12-03)
# 단일 출처(각 도메인 data.py 등)는 util/to_mysql.py가 이 규칙으로 한 번 바꿨다. 새 컬럼을 더할 때도 이 규칙을 따른다.
# check_all()은 6개 도메인 정의서 원본에서 Oracle 타입·64자 넘는 이름이 남았는지 검사한다.
import math, re

# MY-2 A, MY-4 A: 타입 대응
def to_mysql_type(name, typ):
    t = typ.strip()
    m = re.fullmatch(r'NUMBER\((\d+)(?:,\s*(\d+))?\)', t)
    if m:
        p, s = int(m.group(1)), int(m.group(2) or 0)
        if s > 0: return f'DECIMAL({p},{s})'
        if name.endswith('_AMT'): return f'DECIMAL({p},0)'            # 원화 금액 (MY-2 A)
        if p >= 19 or name.endswith('_ID'): return 'BIGINT'            # PK·FK (MY-1 A, MY-2 A)
        if p <= 9: return 'INT'
        if p <= 18: return 'BIGINT'
        return f'DECIMAL({p},0)'
    if t == 'NUMBER': return 'DECIMAL(38,10)'
    m = re.fullmatch(r'VARCHAR2\((\d+)(?:\s+(BYTE|CHAR))?\)', t)
    if m: return f'VARCHAR({m.group(1)})'                              # 글자 수 조정은 MY-3 B 목록 확인 뒤
    m = re.fullmatch(r'RAW\((\d+)\)', t)
    if m:
        n = int(m.group(1))
        return f'BINARY({n})' if n == 32 and name.endswith('_HASH') else f'VARBINARY({n})'
    return {'TIMESTAMP': 'DATETIME(6)', 'BLOB': 'LONGBLOB', 'CLOB': 'LONGTEXT'}.get(t, t)

# MY-4 A: 기본값
DEFAULTS = {'SYSTIMESTAMP': 'CURRENT_TIMESTAMP(6)', 'SYSDATE': '(CURRENT_DATE)'}

# MY-5 A: 정확히 비교해야 하는 문자 컬럼은 utf8mb4_bin (정의서 타입 칸에 " BIN")
BIN_SUFFIX = ('_CD', '_NO', '_URL', '_IP', '_VER', '_YM')
BIN_WORDS = ('IDENTIFIER', 'TOKEN', 'KEY', 'TRANSACTION', 'WAYBILL')
# 명명 NS-49·NS-76·NS-100 정렬 보존 예외 14개: 이름이 바뀌어도 지금 정렬을 지킨다 (정렬 변경 허용 목록이 아니다).
# 키는 (확정 테이블명, 확정 컬럼명). 같은 컬럼 이름이 다른 테이블에 생겨도 예외가 옮겨 가지 않는다 (2026-12-21 보완, 전에는 컬럼 이름만 봄).
# True = utf8mb4_bin 유지, False = 기본 정렬 유지. 목록은 승인 목록 docs/db/naming/approved_changes.json 의 "보존할 정렬" 14행과 같아야 한다.
COLLATION_KEEP = {
    ('SYS_NOTIFICATION_SEND', 'VENDOR_RESULT_CODE_RAW_VAL'): True, ('MBR_EXTERNAL_IDENTITY_LOG', 'PROVIDER_ERROR_RAW_VAL'): True,
    ('PAY_PAYMENT_PROCESSING', 'PG_RESULT_CODE_RAW_VAL'): True, ('PAY_PAYMENT_REFUND_DETAIL', 'PG_RESULT_CODE_RAW_VAL'): True,
    ('PAY_CASH_RECEIPT', 'PG_RESULT_CODE_RAW_VAL'): True, ('PAY_PAYMENT_SUPPLEMENT', 'PG_PROMOTION_CODE_RAW_VAL'): True,
    ('DLV_SHIPMENT_WAYBILL', 'DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL'): True,
    ('SCM_WAREHOUSE', 'REPRESENTATIVE_PHONE_NO'): False, ('MBR_SAVED_PAYMENT_METHOD', 'MASKED_CARD_NO'): False,
    ('PAY_PAYMENT_METHOD_DETAIL', 'MASKED_CARD_NO'): False, ('PAY_PAYMENT_METHOD_DETAIL', 'VIRTUAL_ACCOUNT_NO'): False,
    ('PAY_PAYMENT_METHOD_DETAIL', 'MASKED_TRANSFER_ACCOUNT_NO'): False, ('PAY_PAYMENT_METHOD_DETAIL', 'MASKED_MOBILE_PHONE_NO'): False,
    ('PAY_PAYMENT_REFUND_DETAIL', 'MASKED_REFUND_ACCOUNT_NO'): False}
assert len(COLLATION_KEEP) == 14
# 2차 이후에 이름을 바꾼 칸 (승인 목록 14행 밖). 이름이 바뀌어도 정렬은 그대로 둔다
COLLATION_KEEP[('DLV_PICKUP_WAYBILL', 'DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL')] = True  # NS-117
def binary_collation(name, mysql_type, table=None):
    """utf8mb4_bin 여부. table을 주면 (테이블, 컬럼) 정렬 보존 예외를 먼저 본다. table 없이 예외 컬럼 이름을 부르면 어느 테이블인지 몰라 멈춘다."""
    if not mysql_type.startswith(('VARCHAR', 'CHAR(')) or mysql_type.startswith('CHAR(1)'): return False
    if (table, name) in COLLATION_KEEP: return COLLATION_KEEP[(table, name)]
    assert table is not None or name not in {c for _, c in COLLATION_KEEP}, ('정렬 보존 예외 컬럼은 테이블 이름과 함께 판정한다', name)
    return name.endswith(BIN_SUFFIX) or any(w in name for w in BIN_WORDS)

# MY-6 A: 64자를 넘는 제약·인덱스 이름만 컬럼 부분 단어를 약어 사전으로 줄인다 (테이블 부분은 그대로)
ABBR = {
 'IDENTIFIER': 'IDNT', 'AUTHENTICATION': 'AUTH', 'EXTERNAL': 'EXT', 'ACCOUNT': 'ACCT', 'MEMBER': 'MBR',
 'PREFERENCE': 'PREF', 'DIMENSION': 'DIM', 'CATEGORY': 'CAT', 'SOURCE': 'SRC', 'TARGET': 'TGT',
 'DISCOUNT': 'DSCNT', 'ATTEMPTED': 'ATMPT', 'PREFIX': 'PFX', 'DEVICE': 'DVC', 'MOBILE': 'MOB',
 'PHONE': 'PHN', 'DIGITS': 'DGT', 'LARGE': 'LRG', 'MIDDLE': 'MID', 'SMALL': 'SML', 'SESSION': 'SESS',
 'VENDOR': 'VND', 'SEGMENT': 'SEG', 'PRICE': 'PRC', 'CHANGE': 'CHG', 'REQUEST': 'REQ', 'STYLE': 'STY',
 'COLOR': 'CLR', 'START': 'STRT', 'APPLY': 'APLY', 'TYPE': 'TP', 'YEAR': 'YR', 'LOGIN': 'LGN',
 'NAME': 'NM', 'LAST': 'LST', 'FOUR': '4',
    # 2026-12-05 시스템 SY-1~SY-32 인덱스 2개
    'NORMALIZED': 'NORM', 'FUNCTION': 'FUNC',
    # 2026-12-06 도메인 통합 DG-4 A로 관리자 테이블 이름이 길어져 인덱스 1개
    'PROCESSED': 'PROC',
}
# 단어 약어로도 넘으면 여러 단어 컬럼 이름 전체를 줄이는 구 약어 (먼저 적용)
# 명명 NS-31·NS-56·NS-60·NS-69·NS-85 제약·인덱스 이름 전용 약어. 옛 구 약어(DCT_CD, OISH_ID 등)보다 먼저 적용해야 해서 앞에 둔다
ABBR_PHRASE = {'STYLE_DISPLAY_CONTENT_HIST_ID': 'SDCH_ID', 'STYLE_DISPLAY_CONTENT_TYPE_CD': 'SDCT', 'CONTENT_VER': 'CV',
               'AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID': 'ACB_OISH_ID', 'MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID': 'MCR_ADMIN_USER_ID',
               'SOURCE_SHIPMENT_REQUEST_ITEM_ID': 'SOURCE_SRI_ID', 'SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID': 'SDC_BY_ADMIN_USER_ID',
               'COURIER_RETURNED_QTY_CONFIRMED_BY_ADMIN_USER_ID': 'CRQC_BY_ADMIN_USER_ID',
               'VERIFICATION_PURPOSE_CD': 'VP_CD', 'VERIFICATION_TARGET_TYPE_CD': 'VTT_CD', 'PRICE_CHANGE_REQUEST_ID': 'PCR_ID', 'STYLE_COLOR_ID': 'SC_ID', 'PRICE_ROW_TYPE_CD': 'PRT_CD', 'APPLY_START_AT': 'APL_ST_AT',
               'ORDER_ITEM_STATUS_HIST_ID': 'OISH_ID', 'AUTO_CONFIRM_BASIS_STATUS_HIST_ID': 'ACB_SH_ID',  # 주문 OC-293 A (2026-12-04)
               'OUT_OF_STOCK_PROCESS_KEY_VAL': 'OOS_PROCESS_KEY_VAL',  # 결제 PYC-157 A
               'MANUAL_CHECK_RESOLVER_ADMIN_USER_ID': 'MCR_ADMIN_USER_ID',  # 결제 PYC-215 A (2026-12-12)
               'DISPLAY_CONTENT_TYPE_CD': 'DCT_CD', 'CONTENT_VERSION_NO': 'CV_NO', 'DISPLAY_END_AT': 'DE_AT',
               'ORIGINAL_ADJUSTMENT_LEDGER_ID': 'OAL_ID', 'RECONCILIATION_DIFFERENCE_ID': 'RDF_ID', 'HANDLER_ADMIN_USER_ID': 'HAU_ID', 'DIFFERENCE_RESOLUTION_CD': 'DRS_CD',
               'SUBJECT_TYPE_CD': 'ST_CD', 'SUBJECT_REF_VAL': 'SR_VAL'}  # 시스템 SY-79 A (2026-12-17)  # 정산 WC-16 A (2026-12-12)  # 상품 PC-197 A (2026-12-04)  # 결제 PYC-157 A (2026-12-04)
# 명명규칙 승인 목록의 제약 이름 중 자동 이름 규칙(컬럼·테이블 이름 + 약어 + 해시)과 다르게 확정된 것 (NS-31~NS-113 반영 목록).
# 자동으로 만든 이름 -> 승인된 이름. 해시로 줄인 이름은 이름을 바꾸기 전 해시를 그대로 지킨다
NAME_OVERRIDE = {
    'CK_INV_STOCK_COMMITMENT_EVENT_BEFORE_REMAINING_INSPECTED__9b2861': 'CK_INV_STOCK_COMMITMENT_EVENT_INSPECTION_NORMAL_QTY_LEFT__01fbbc',
    'CK_INV_STOCK_COMMITMENT_EVENT_BEFORE_EARLY_ALLOCATION_GEN_ff9169': 'CK_INV_STOCK_COMMITMENT_EVENT_GENERAL_ORDERABLE_QTY_BEFOR_445168',
    'CK_INV_STOCK_EXCEPTION_LAST_BOOK_QTY': 'CK_INV_STOCK_EXCEPTION_LAST_FIRST_BOOK_QTY',
    'CK_INV_STOCK_EXCEPTION_LAST_COMPARED_QTY': 'CK_INV_STOCK_EXCEPTION_LAST_FIRST_COMPARED_QTY',
    'CK_ORD_MEMBER_ORDER_DETAIL_ORDER_MONTHLY_FREE_RETURN_EXCH_3c61b4': 'CK_ORD_MEMBER_ORDER_DETAIL_ORDER_MONTHLY_FREE_RETURN_EXCH_fb5a73',
    'CK_PAY_PAYMENT_REFUND_CASH_RECEIPT_TARGET_CANCEL_AMT': 'CK_PAY_PAYMENT_REFUND_CASH_RECEIPT_TARGET_REFUND_AMT',
    'CK_PAY_PAYMENT_REFUND_DETAIL_CARD_ISSUER_INSTANT_DISCOUNT_dbed8e': 'CK_PAY_PAYMENT_REFUND_DETAIL_CARD_ISSUER_INSTANT_DISCOUNT_a1c0ec',
    'CK_PAY_PAYMENT_REFUND_DETAIL_EASY_PAY_PROVIDER_INSTANT_DI_cb4c2d': 'CK_PAY_PAYMENT_REFUND_DETAIL_EASY_PAY_PROVIDER_INSTANT_DI_133859',
}
MAXLEN = 64
def short_name(full, table):
    if len(full) <= MAXLEN: return full
    pre = full[:3]; assert full[3:].startswith(table + '_'), (full, table)
    part = full[3 + len(table) + 1:]
    s = pre + table + '_' + '_'.join(ABBR.get(w, w) for w in part.split('_'))
    if len(s) > MAXLEN:
        for k, v in ABBR_PHRASE.items(): part = re.sub(rf'(^|_){k}(?=_|$)', rf'\g<1>{v}', part)
        s = pre + table + '_' + '_'.join(ABBR.get(w, w) for w in part.split('_'))
    assert len(s) <= MAXLEN, f'약어 사전으로도 64자를 넘음 (ABBR에 단어를 더한다): {s} ({len(s)})'
    return s

# MY-3 B: 한글이 들어가는 문자 컬럼 판단 (도메인별 목록 확인용. 회원은 C-229 A로 확정해 반영함)
# 회원 C-229 A·C-230 A(2026-12-03)로 더함: 행위자 식별자 `_BY`, UTM 값, 도메인, 마스킹 카드 번호, 월일 숫자
EN_SUFFIX = ('_CD', '_NO', '_URL', '_IP', '_VER', '_YM', '_YN', '_ENC', '_HASH', '_ID', '_JSON', '_BY')
EN_WORDS = ('IDENTIFIER', 'TOKEN', 'KEY', 'TRANSACTION', 'WAYBILL', 'EMAIL', 'ENGLISH', 'CODE', 'HASH', 'VERSION', 'AGENT',
            'UTM_', 'DOMAIN', 'MASKED_CARD', 'MONTH_DAY')
def korean_text(name, ko=''):
    if name.endswith(EN_SUFFIX) or any(w in name for w in EN_WORDS): return False
    if '영문' in ko: return False
    return True
def char_len(byte_len): return math.ceil(byte_len / 3)

# MY-13 A: COMMENT 한도
COMMENT_COL, COMMENT_TABLE = 1024, 2048
def comment_over(ko, en, desc, limit=COMMENT_COL):
    return len(f'{ko} | {en} | {desc}') > limit

ORACLE_TYPE = re.compile(r"^(VARCHAR2|NUMBER|RAW|TIMESTAMP$|BLOB$|CLOB$)")

# 2026-12-04 사용자 결정 도구-1 A: 정의서를 만들 때 MySQL에서 만들 수 없는 설계를 경고로 찍는다(빌드는 멈추지 않음).
# 6개 도메인 data.py의 T(테이블 dict 목록)를 그대로 받는다. 컬럼은 그룹 튜플 목록(상품·주문·결제·배송·재고)이나 컬럼 튜플 목록(회원).
# 검사: ① 이름 64자 ② Oracle 타입 ③ CHECK가 자기 AUTO_INCREMENT 컬럼을 씀 ④ 파티션 테이블의 FK(걸기·받기)
#       ⑤ 파티션 테이블 PK에 파티션 키 ⑥ FK 컬럼 인덱스(PK·UK·IX 문구에 컬럼 이름이 있는지로 본다)
# 정의서의 CHECK·인덱스 칸은 문장이라 문구로 판단한다. 경고가 사실과 다르면 이 함수를 고친다.
_NAME = re.compile(r'`((?:PK|FK|UK|IX|CK)_[A-Z0-9_]+)`')
_WORD = lambda w: re.compile(r'(?<![A-Z0-9_])' + re.escape(w) + r'(?![A-Z0-9_])')
def _cols(t):
    out = []
    for g in t['cols']:
        if isinstance(g, tuple) and len(g) == 2 and isinstance(g[1], list): out += [c for c in g[1] if isinstance(c, tuple)]
        elif isinstance(g, tuple): out.append(g)
    return out
def _parted(t): return not str(t.get('part', '없음')).startswith(('없음', '-', '')) or ('RANGE' in str(t.get('part', '')) and not str(t.get('part', '')).startswith('없음'))
def _fk(c):
    k = str(c[6]) if len(c) > 6 else ''
    return 'FK' in k and 'FK 없음' not in k and '복합 FK' not in k and 'FK 예정' not in k
def check_tables(domain, T, out=None):
    w = []
    parted = {t['t'] for t in T if _parted(t)}
    for t in T:
        tn, cs = t['t'], _cols(t)
        texts = [str(x) for x in (t.get('idx') or [])]
        chk = [str(x) for x in (t.get('check') or [])]
        for n in [tn] + [c[0] for c in cs] + _NAME.findall(re.sub(r'원래 이름 `[^`]*`', '', ' '.join(texts + chk))):
            if len(n) > MAXLEN: w.append(f'{tn}: 이름 {len(n)}자 `{n}` (64자 한도, MY-6 A)')
        for c in cs:
            if ORACLE_TYPE.match(str(c[3])): w.append(f'{tn}.{c[0]}: Oracle 타입 `{c[3]}` (MY-2 A)')
        pk = str(t.get('pk', ''))
        if 'AUTO_INCREMENT' in pk and cs:
            ai = cs[0][0]; rx = _WORD(ai)
            for s in chk:
                for code in re.findall(r'`([^`]*)`', s):
                    if rx.search(code) and re.search(r'<>|!=|[<>]=?|=', code):
                        w.append(f'{tn}: CHECK가 AUTO_INCREMENT 컬럼 {ai}를 씀 `{code}` (MySQL에서 만들 수 없음)')
        if tn in parted:
            for c in cs:
                if _fk(c): w.append(f'{tn}.{c[0]}: 파티션 테이블이 FK를 검 (MY-7 A)')
            keys = [c[0] for c in cs if '파티션 키' in str(c[6] if len(c) > 6 else '')]
            for k in keys:
                if not _WORD(k).search(pk): w.append(f'{tn}: PK에 파티션 키 {k}가 없음 (MY-7 A)')
        for c in cs:
            k = str(c[6]) if len(c) > 6 else ''
            if _fk(c):
                for p in re.findall(r'FK[^`]*`([A-Z][A-Z0-9_]+)`', k):
                    if p in parted: w.append(f'{tn}.{c[0]}: 파티션 테이블 {p}를 FK로 가리킴 (MY-7 A)')
                if c is not cs[0] and 'PK' not in k and 'UK' not in k and c[0] not in ' '.join(texts) + pk \
                        and short_name(f'IX_{tn}_{c[0]}', tn) not in ' '.join(texts):  # 약어로 줄인 인덱스 이름 (명명 NS-31 등)
                    w.append(f'{tn}.{c[0]}: FK 컬럼 인덱스가 정의서에 없음 (MySQL은 FK에 인덱스가 필요)')
    for x in w: print(f'[MySQL 검사 {domain}] {x}', file=out)
    return w

def check_all():
    import importlib, os, sys
    here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    n = 0
    for dom, d in (('회원', 'cols'), ('상품', 'prd'), ('주문', 'ord'), ('결제', 'pay'), ('배송', 'dlv'), ('재고', 'inv'), ('창고', 'wms'), ('공통', 'common'), ('관리자', 'adm'), ('시스템', 'sys'), ('배치', 'bat'), ('알림', 'ntf'), ('클레임', 'clm'), ('프로모션', 'prm'), ('전시', 'dsp'), ('리뷰', 'rvw'), ('고객센터', 'cs'), ('통계', 'stat'), ('정산', 'stl'), ('생산·소싱', 'sou'), ('AI', 'aidb')):  # 정산은 2026-12-12(모두 2차)  # 통계는 2026-12-10 ST-1~ST-38  # 고객센터는 2026-12-08(모두 2차), 전시는 2026-12-07(모두 2차), 클레임·프로모션은 2026-12-06(모두 2차), WMS는 2026-12-05 WC-1~WC-12, 공통코드는 CM-1~CM-25, 배치는 BT-1~BT-24, 알림은 NT-1~NT-28
        sys.path.insert(0, os.path.join(here, d)); sys.modules.pop('data', None)
        try:
            n += len(check_tables(dom, importlib.import_module('data').T))
        finally:
            sys.path.pop(0); sys.modules.pop('data', None)
    print(f'MySQL 검사: 경고 {n}개')
    return n

if __name__ == '__main__':  # python3 tools/pdfgen/util/mysql.py
    check_all()
