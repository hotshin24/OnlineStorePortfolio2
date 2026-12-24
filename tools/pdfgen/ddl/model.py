# DDL 생성기 입력: 10개 단일 출처(6개 도메인, 공통코드, 창고, 관리자, 배치 IM-72 A)를 읽어 1차 테이블 목록을 만든다 (구현 결정 IM-12 A, IM-14 A).
# 회원은 단일 출처가 cols/data.py + cols/order.py라 어댑터로 읽는다(컬럼 순서는 order.py COL_GROUPS, 차수는 order.py PHASE).
# 공통 컬럼(개인정보 보유 4, 시스템 6, 논리 삭제 3)은 렌더러와 같은 정의를 여기에 다시 적는다(IM-14 A). 정의서 렌더러를 고치면 함께 고친다.
import os, sys, importlib.util

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))  # tools/pdfgen

# (접두어, 폴더, Flyway 순서). 테이블 생성은 이 순서(FK 순서, IM-4 A), 앞 도메인을 가리키는 FK는 도메인 파일 끝, 뒤 도메인을 가리키는 FK는 마지막 파일.
DOMAINS = [('CMM', 'common'), ('ADM', 'adm'), ('BAT', 'bat'), ('SYS', 'sys'), ('WMS', 'wms'), ('MBR', 'cols'), ('PRD', 'prd'), ('INV', 'inv'),
           ('ORD', 'ord'), ('PAY', 'pay'), ('DLV', 'dlv')]
# 시스템(sys)은 1차 테이블 10개 중 관리자 로그인에 쓰는 2개만 (구현 결정 IM-116 A, IM-118 A). 나머지는 그대로 1차 DDL 밖
ONLY = {'sys': ('SYS_STATUS_HIST', 'SYS_VERIFICATION_CODE', 'SYS_PII_ACCESS_LOG', 'SYS_PII_ACCESS_LOG_SUBJECT', 'SYS_ADMIN_ACTION_LOG', 'SYS_DATA_CHANGE_LOG', 'SYS_RETIRED_KEY', 'SYS_EXTERNAL_VENDOR', 'SYS_BUSINESS_CALENDAR',
                'SYS_PII_ARCHIVE')}  # 분리 보관: 시스템 SY-80 A, 다운로드 대상 상세: 구현 IM-690 A, 외부 업체·영업일 달력: 구현 IM-544 A, 재사용 금지 값: 상품 승인 전 삭제 품번 (구현 IM-270 A), 상태 이력: 상품 검수 (구현 IM-178 A), 작업 로그: 통계 내려받기 (IM-215 A), 데이터 변경 로그: 회원 변경 (IM-239 A)
# 같은 V 파일에 이어 붙이는 다른 단일 출처의 1차 테이블: 통계(stat)는 운영 기반 묶음 안의 부라 시스템 V4에 (구현 IM-213 A)
EXTRA = {'sys': [('stat', ('SYS_STAT_DAILY_SALES', 'SYS_STAT_DAILY_MEMBER')),
                 ('ntf', ('SYS_NOTIFICATION_TEMPLATE', 'SYS_NOTIFICATION_SEND'))]}  # 알림 2개 (구현 IM-226 A, 템플릿을 먼저: 발송 복합 FK)
# 클레임 4개는 주문 V9에 이어 붙이고 대응 파일은 따로 sql_CLM.py (2026-12-20 클레임 CL-107 A, 차수-20). 세 번째 칸 = 대응 파일 접두어
EXTRA['ord'] = [('clm', ('CLM_CLAIM', 'CLM_CLAIM_ITEM', 'CLM_CLAIM_STATUS_HIST', 'CLM_CLAIM_SETTLEMENT'), 'CLM')]
# 기존 V 파일 뒤에 따로 두는 도메인: (접두어, 폴더, 파일 이름). 번호가 밀리지 않게 V1~V12 순서에 넣지 않는다 (AI-81 A, 2026-12-24)
TAIL = [('AI', 'aidb', 'V28__sys_ai.sql')]
LATER = ('SYS_',)  # 1차 DDL에 없는 SYS_ 테이블(시스템): FK 제약을 만들지 않고 나중 파일로 (IM-8 A, IM-12 A). 관리자·공통코드는 도메인 통합으로 SYS_ 이름이지만 1차 DDL에 있어 FK를 건다

TS = 'DATETIME(6)'
SYS = [
 ('CREATED_BY_TYPE_CD', '생성 행위자 유형 코드', 'Created By Actor Type Code', 'VARCHAR(20)', 'N', '', 'CK (행위자 유형 6개)', 'MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST (선행 결정 8).'),
 ('CREATED_BY', '생성 행위자 식별 값', 'Created By Actor Identifier', 'VARCHAR(100)', 'N', '', '', '유형에 따른 회원 ID, 관리자 ID, 업체 코드 등.'),
 ('CREATED_AT', '행 생성 일시', 'Created At', TS, 'N', 'CURRENT_TIMESTAMP(6)', '', ''),
 ('UPDATED_BY_TYPE_CD', '최종 수정 행위자 유형 코드', 'Updated By Actor Type Code', 'VARCHAR(20)', 'Y', '', 'CK (행위자 유형 6개)', '수정 전에는 NULL (규칙 1).'),
 ('UPDATED_BY', '최종 수정 행위자 식별 값', 'Updated By Actor Identifier', 'VARCHAR(100)', 'Y', '', '', '수정 전에는 NULL (규칙 1).'),
 ('UPDATED_AT', '행 최종 수정 일시', 'Updated At', TS, 'Y', '', '', '수정 전에는 NULL (규칙 1).'),
]
DEL = [
 ('DELETED_BY_TYPE_CD', '삭제 행위자 유형 코드', 'Deleted By Actor Type Code', 'VARCHAR(20)', 'Y', '', 'CK (행위자 유형 6개)', '논리 삭제 테이블만 (선행 결정 4).'),
 ('DELETED_BY', '삭제 행위자 식별 값', 'Deleted By Actor Identifier', 'VARCHAR(100)', 'Y', '', '', ''),
 ('DELETED_AT', '논리 삭제 일시', 'Deleted At', TS, 'Y', '', '', 'NULL이면 삭제되지 않은 행. 조회 시 DELETED_AT IS NULL.'),
]
PII = [
 ('PII_RETENTION_REASON_CD', '개인정보 보유 사유 코드', 'Personal Information Retention Reason Code', 'VARCHAR(40)', 'Y', '', 'CK (값 목록)', 'CMM_CODE 보유 기간 코드 (선행 결정 7).'),
 ('PII_RETENTION_BASE_DT', '개인정보 보유 기산일', 'Personal Information Retention Base Date', 'DATE', 'Y', '', '', '행의 법정 보유 사유에 따른 기산일.'),
 ('PII_RETENTION_END_DT', '개인정보 보유 만료일', 'Personal Information Retention End Date', 'DATE', 'Y', '', '', '개인정보 보유 기간의 마지막 날. 만료일을 직접 기준으로 사용하는 경우 다음 날부터 파기 대상에 포함된다. 실제 파기 기준과 처리 방식은 테이블별 확정 정책을 따른다.'),
 ('PII_PURGED_AT', '개인정보 파기 완료 일시', 'Personal Information Purged At', TS, 'Y', '', '', ''),
]
ACTOR_TYPES = ('MEMBER', 'ADMIN', 'SYSTEM', 'BATCH', 'EXTERNAL', 'GUEST')


def _load(folder, f='data.py'):
    p = os.path.join(HERE, folder)
    for k in ('data', 'order', 'cmm'): sys.modules.pop(k, None)
    sys.path.insert(0, p)
    spec = importlib.util.spec_from_file_location(f'ddl_{folder}_{f[:-3]}', os.path.join(p, f))
    m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
    sys.path.pop(0)
    return m


def biz_cols(t):
    out = []
    for g in t['cols']:
        if isinstance(g, tuple) and len(g) == 2 and isinstance(g[1], list): out += [c for c in g[1] if isinstance(c, tuple)]
        elif isinstance(g, tuple): out.append(g)
    return out


def load_all():
    """[(접두어, 폴더, 모듈, [1차 테이블 dict (cols는 업무 컬럼 튜플 목록, sys는 공통 컬럼 튜플 목록)])]"""
    res = []
    for pre, folder in DOMAINS:
        m = _load(folder)
        if folder == 'cols':
            o = _load('cols', 'order.py'); ph, tg = o.PHASE, o.TABLE_GROUPS
        else:
            ph, tg = m.PHASE, getattr(m, 'TABLE_GROUPS', None)
        order = [x for g, ns in tg for x in ns] if tg else [t['t'] for t in m.T]
        by = {t['t']: t for t in m.T}
        ts = []
        for name in order:
            if not str(ph.get(name, '2차')).startswith('1차'): continue
            if folder in ONLY and name not in ONLY[folder]: continue
            t = dict(by[name])
            cs = biz_cols(t)
            if folder == 'cols':  # 회원 컬럼 순서는 order.py
                names = [n for g, ns in o.COL_GROUPS[name] for n in ns]
                cb = {c[0]: c for c in cs}
                assert sorted(names) == sorted(cb), (name, set(names) ^ set(cb))
                cs = [cb[n] for n in names]
            t['biz'] = cs
            pii = [c[:6] + ('',) + c[7:] if folder == 'cols' and c[0] == 'PII_RETENTION_REASON_CD' else c for c in PII]  # 회원 정의서는 보유 사유 CK 없음 (cols/render.py)
            t['sys'] = (pii if t.get('pii') else []) + SYS + (DEL if t.get('ldel') else [])
            t['dom'] = pre
            ts.append(t)
        for xe in EXTRA.get(folder, []):
            xf, names = xe[0], xe[1]
            xm = _load(xf); xby = {t['t']: t for t in xm.T}
            for name in names:
                assert str(xm.PHASE.get(name, '2차')).startswith('1차'), (xf, name)
                t = dict(xby[name]); t['biz'] = biz_cols(t)
                t['sys'] = (PII if t.get('pii') else []) + SYS + (DEL if t.get('ldel') else [])
                t['dom'] = xe[2] if len(xe) > 2 else pre; t['_codes'] = getattr(xm, 'CODES', {})
                ts.append(t)
        res.append((pre, folder, m, ts))
    for pre, folder, _f in TAIL:
        m = _load(folder); by = {t['t']: t for t in m.T}; ts = []
        for name in [n for _g, ns in m.TABLE_GROUPS for n in ns]:
            t = dict(by[name]); t['biz'] = biz_cols(t); t['dom'] = pre
            # pii_nn: 보유 사유·기산일·만료일을 행을 만들 때 모두 채우는 테이블 (AI 실행)
            pii = [c[:4] + ('N',) + c[5:6] + ('',) + c[7:] if t.get('pii_nn') and c[0] != 'PII_PURGED_AT' else c for c in PII]
            t['sys'] = (pii if t.get('pii') else []) + SYS + (DEL if t.get('ldel') else [])
            t['_codes'] = {**m.CODES, **{c: v for (tn, c), v in m.CODES_BY_TABLE.items() if tn == name}}
            ts.append(t)
        res.append((pre, folder, m, ts))
    return res
