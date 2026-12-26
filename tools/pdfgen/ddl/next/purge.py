"""주문 10년 삭제 프로시저(ORD_TEN_YEAR_PURGE_ONE)를 단계에서 조립한다. 주인은 2번이다.
프로시저는 일부만 고칠 수 없어 뒤 V 파일이 앞의 것을 통째로 덮어쓴다. 그래서 세션마다 전체를 쓰지 않고 STEPS에 자기 단계만 더하고, 2번이 next에 합칠 때 모든 단계를 담은 하나를 새 V 파일로 만든다.
빠진 단계 찾기: 지우는 테이블을 FK로 가리키는 자식 테이블은 ① 여기서 지우거나 ② 남아 있으면 주문을 건너뛰거나(SKIP) ③ NOT_NEEDED에 까닭이 있어야 한다. 아니면 --check가 실패한다.
  단계 하나를 빼면 --check가 실패하는지는 test_purge.py가 단계마다 하나씩 빼며 본다. FK가 없는 참조(값 참조)는 찾지 못하므로 REFS에 적는다.
사용: python3 tools/pdfgen/ddl/next/purge.py --check | --out <V 파일 경로>
"""
import glob, os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, os.path.dirname(HERE))
import gen_next as N
sys.path.insert(0, os.path.join(N.ROOT, 'tools', 'pdfgen', 'dlv'))
import purge_p2 as DLV2   # 배송 2차의 단계 (주인 8번)
import importlib.util as _u
def _p2(folder):
    sp = _u.spec_from_file_location(f'purge_p2_{folder}', os.path.join(N.ROOT, 'tools', 'pdfgen', folder, 'purge_p2.py')); m = _u.module_from_spec(sp); sp.loader.exec_module(m); return m
PRM2, PAY2, ORD2 = _p2('prm'), _p2('pay'), _p2('ord')   # 할인·쿠폰과 결제 2차의 단계 (주인 15번)
sys.path.insert(0, os.path.join(N.ROOT, 'tools', 'pdfgen', 'rvw'))
import purge_p3 as RVW3   # 상품평의 단계 (순서는 17번)
_sw = _u.spec_from_file_location('wms_purge_p4', os.path.join(N.ROOT, 'tools', 'pdfgen', 'wms', 'purge_p4.py')); WMS4 = _u.module_from_spec(_sw); _sw.loader.exec_module(WMS4)   # 선반 창고의 작업 기록 (17번)
import importlib.util as _iu   # 고객센터의 단계 (주인 9번). 파일 이름이 상품평 것과 같아 경로로 읽는다
_sp = _iu.spec_from_file_location('cs_purge_p3', os.path.join(N.ROOT, 'tools', 'pdfgen', 'cs', 'purge_p3.py')); CS3 = _iu.module_from_spec(_sp); _sp.loader.exec_module(CS3)
_sc = _u.spec_from_file_location('clm_purge_p4', os.path.join(N.ROOT, 'tools', 'pdfgen', 'clm', 'purge_p4.py')); CLM4 = _u.module_from_spec(_sc); _sc.loader.exec_module(CLM4)   # 판매 후 환불 상세 (주인 10번, WC-466 A)
MIG = os.path.join(N.ROOT, 'db', 'migration'); BASE = 'V26__purge_batch_events.sql'; PROC = 'ORD_TEN_YEAR_PURGE_ONE'
# 끼우는 자리: V26의 문장 바로 앞. 이 문장이 바뀌면 멈춘다
SLOT = {
    'SKIP': "  -- 번호 보관 (",                                    # 밖에서 가리키는 행이 있으면 주문을 건너뛰는 조건의 끝
    'BEFORE_SHIPMENT': "  DELETE FROM DLV_SHIPMENT_STATUS_HIST\n",   # 배송 행을 지우기 전 (번호 보관은 끝난 뒤)
    **DLV2.NEW_SLOT,                                                 # 출고 요청을 지운 뒤, 운송장을 지우기 전
    'BEFORE_PAYMENT': "  DELETE FROM PAY_CASH_RECEIPT ",
    **PAY2.NEW_SLOT,                                                 # 결제 환불을 지운 뒤, 결제를 지우기 전
    'BEFORE_CLAIM': "  DELETE FROM CLM_CLAIM_STATUS_HIST ",
    'BEFORE_ORDER': "  DELETE FROM ORD_ORDER_ITEM_DETAIL ",
    'AFTER_ORDER': "  SET p_result = 'DELETED';",                       # 주문 행이 가리키는 행 (회원 쿠폰)
}
# (이름, 자리, 차수, 근거, SQL[, 필요한 작업 코드들]). 필요한 작업은 이 단계보다 먼저 돌아야 하는 배치이고, 그 작업 행을 넣는 V 파일이 없으면 검사가 실패한다.
# SQL 안에서 주문 번호는 p_order, 지울 출고는 TMP_ORD10_SHIPMENT(SHIPMENT_ID)
STEPS = [
    *CLM4.STEPS,    # 환불 요청, 클레임 상품, 운송장 상품, 출고 요청 상품을 가리켜 넷보다 먼저
    *CS3.STEPS,     # 문의의 칸을 비우는 일은 상품평과 클레임을 지우기 전이어야 한다
    *DLV2.STEPS, *PRM2.STEPS, *PAY2.STEPS, *ORD2.STEPS, *RVW3.STEPS, *WMS4.STEPS,
]
# 지우는 테이블을 가리키지만 이 프로시저가 지우지 않아도 되는 자식: {(자식, 부모): 까닭}
NOT_NEEDED = {
    **DLV2.NOT_NEEDED, **PAY2.NOT_NEEDED,
}
# 건너뛰는 단계(SKIP)가 막는 참조: {단계 이름: {(자식, 부모)}}. SQL에 표 이름이 나온다고 막은 것으로 보지 않고 여기 적은 것만 본다 (8번이 찾은 빈틈)
GUARDS = {
    DLV2.STEPS[0][0]: {('DLV_SHIPMENT_REQUEST', 'DLV_WAYBILL_ACCIDENT'), ('DLV_SHIPMENT_STATUS_HIST', 'DLV_WAYBILL_ACCIDENT'),
                       ('DLV_SHIPMENT_REQUEST', 'DLV_PICKUP_REQUEST'), ('DLV_PICKUP_REQUEST_ITEM', 'DLV_PICKUP_REQUEST_ITEM')},
    **RVW3.GUARDS, **WMS4.GUARDS,
}
# 자식 행을 지우지 않고 가리키는 칸만 비우는 단계: {단계 이름: {(자식, 부모)}}. 그 단계가 있을 때만 막은 것으로 본다
CLEARS = {CS3.STEPS[0][0]: set(CS3.NOT_NEEDED), **RVW3.CLEARS}
# 참조가 아니라 업무 상태를 보고 건너뛰는 단계. 참조 검사로는 빠진 것을 알 수 없어 test_purge_db.py가 상태를 만들어 확인한다
STATE_ONLY = {PRM2.STEPS[0][0], PAY2.STEPS[0][0], WMS4.STEPS[0][0]}
# 자식도 이 프로시저가 지우지만 다른 주문의 행이 가리킬 수 있어, 건너뛰는 단계가 꼭 있어야 하는 참조
CROSS = [
    ('DLV_SHIPMENT_REQUEST', 'DLV_WAYBILL_ACCIDENT'), ('DLV_SHIPMENT_STATUS_HIST', 'DLV_WAYBILL_ACCIDENT'),
    ('DLV_SHIPMENT_REQUEST', 'DLV_PICKUP_REQUEST'), ('DLV_PICKUP_REQUEST_ITEM', 'DLV_PICKUP_REQUEST_ITEM'),
]
# FK 없이 값으로 가리키는 자식: (자식, 부모). FK 자식과 똑같이 본다
REFS = [
    ('DLV_PICKUP_REQUEST', 'ORD_ORDER'), ('DLV_PICKUP_REQUEST', 'CLM_CLAIM'), ('DLV_PICKUP_REQUEST_ITEM', 'CLM_CLAIM_ITEM'),  # 배송 2차: 주문·클레임 번호를 값으로 가짐 (DC-194 A)
    *PAY2.REFS,
    ('PRM_DISCOUNT_POLICY_BUDGET_LEDGER', 'ORD_ORDER'), ('PRM_DISCOUNT_POLICY_BUDGET_LEDGER', 'ORD_ORDER_ITEM'), ('PRM_DISCOUNT_POLICY_BUDGET_LEDGER', 'PAY_PAYMENT'),
    ('PRM_MEMBER_COUPON', 'ORD_ORDER'), ('PRM_MEMBER_COUPON', 'CLM_CLAIM'), ('PRM_MEMBER_COUPON_HIST', 'ORD_ORDER'), ('PRM_MEMBER_COUPON_HIST', 'ORD_ORDER_ITEM'), ('PRM_MEMBER_COUPON_HIST', 'CLM_CLAIM'),
]


# 아직 단계가 없는 것을 아는 표와 까닭. --check는 계속 실패로 알려 main에 올리지 못하게 하고, --out만 이 표들을 빼고 본다. 단계를 받으면 지운다
WAITING = {}
# 4차 입고: 회수·출고 운송장과 클레임 상품을 가리키는 칸은 고객 반품 입고를 열 때까지 비어 있다 (지금 서버는 생산 입고만 받음, 17번). 그 입고를 열기 전에 단계를 만든다
WAITING.update({t: '17번: 고객 반품 입고를 열 때' for t in ('SCM_RECEIPT', 'SCM_RECEIPT_LINE')})


def latest(proc, file, folder=MIG):
    """file이 1차(V49까지)에서 proc을 마지막으로 정의한 파일이 아니면 멈춘다. 옛 글로 다시 만들면 1차에서 고친 조건이 되돌아간다"""
    have = [(int(re.match(r'V(\d+)__', f)[1]), f) for f in os.listdir(folder) if re.match(r'V\d+__.*\.sql$', f) and int(re.match(r'V(\d+)__', f)[1]) < 50
            and re.search(rf'CREATE PROCEDURE {proc}\(', open(os.path.join(folder, f), encoding='utf-8').read())]
    assert have and max(have)[1] == file, f'{proc}: 바탕은 {file}인데 1차의 마지막 정의는 {max(have)[1] if have else "없음"}'


def base(folder=MIG):
    latest(PROC, BASE, folder)
    s = open(os.path.join(folder, BASE), encoding='utf-8').read()
    m = re.search(r'CREATE PROCEDURE ' + PROC + r'\(.*?\nEND(?: one)?\$\$\n', s, re.S); assert m, PROC + '을 V26에서 찾지 못함'; return m[0]


def assemble(steps, folder=MIG):
    s = base(folder)
    for slot, mark in SLOT.items():
        assert s.count(mark) == 1, (slot, '끼울 자리를 찾지 못함')
        add = ''.join(f'  -- [{ph}] {name} ({basis})\n{sql.strip(chr(10))}\n' for name, sl, ph, basis, sql, *_j in steps if sl == slot)
        if add: s = s.replace(mark, add + '\n' + mark)
    return s


def deleted(sql): return set(x for x in re.findall(r'\bDELETE\s+(?:\w+\s+)?FROM\s+(\w+)', sql) if not x.startswith('TMP_'))


def check(steps, folder=MIG, not_needed=None, refs=None, guards=None, cross=None):
    not_needed = NOT_NEEDED if not_needed is None else not_needed; refs = REFS if refs is None else refs
    guards = GUARDS if guards is None else guards; cross = CROSS if cross is None else cross
    guarded = set().union(*(guards.get(x[0], ()) for x in steps if x[1] == 'SKIP'), *(CLEARS.get(x[0], ()) for x in steps))
    tabs, fks = N.state(folder); sql = N.strip_comments(assemble(steps, folder)); gone = deleted(sql); first = N.strip_comments(base(folder)); head = first[:first.index('INSERT INTO SYS_RETIRED_KEY')]; bad = []
    for t in sorted(gone - set(tabs)): bad.append(f'없는 테이블을 지움: {t}')
    kids = {(c, p) for c, _x, p, _y in fks.values()} | {(c, p) for c, p in refs if c in tabs}
    for c, p in sorted(kids):
        if p not in gone or c in gone or (c, p) in guarded or c == p or (c, p) in not_needed: continue
        if re.search(rf'\b{c}\b', head): continue      # 1차(V26)의 건너뛰는 조건에서 봄
        bad.append(f'빠진 단계: {c}가 지우는 테이블 {p}를 가리킴')
    for c, p in cross:
        if c in tabs and p in gone and (c, p) not in guarded: bad.append(f'빠진 단계: 다른 주문의 {c}가 {p}를 가리키면 건너뛰는 조건이 없음')
    seed = ''.join(m for f in glob.glob(os.path.join(folder, 'V*__*.sql')) if not os.path.basename(f).startswith('._') for m in re.findall(r'INSERT INTO SYS_BATCH_JOB .*?;[ \t]*\n', open(f, encoding='utf-8').read(), re.S))
    for x in steps:
        for j in (x[5] if len(x) > 5 else ()):
            if f"'{j}'" not in seed: bad.append(f'단계 "{x[0]}"에 필요한 작업 행이 없음: {j}')
    for k in not_needed:
        if k not in kids: bad.append(f'NOT_NEEDED에 있으나 그런 참조가 없음: {k}')
    return bad, gone


def main():
    bad, gone = check(STEPS)
    for b in bad: print('✗', b)
    print(f'단계 {len(STEPS)}개, 지우는 테이블 {len(gone)}개, 문제 {len(bad)}개')
    if '--out' in sys.argv and not [b for b in bad if not any(b.startswith(f'빠진 단계: {t}가 ') for t in WAITING)]:
        f = sys.argv[sys.argv.index('--out') + 1]; n = os.path.basename(f)
        names = '\n'.join(f'--   [{ph}] {name}: {basis}' for name, _s, ph, basis, _q, *_j in STEPS)
        open(f, 'w', encoding='utf-8').write(f'-- {n}: 주문 10년 삭제 프로시저를 지금까지의 모든 단계로 다시 만든다 (주인 2번).\n-- tools/pdfgen/ddl/next/purge.py가 만든다. 손으로 고치지 않고 STEPS를 고친다. 1차 단계(V26)에 더한 것:\n{names}\n' + (f'-- 아직 없는 단계: {", ".join(sorted(WAITING))}\n' if bad else '') + '\n'
                                              f'SET NAMES utf8mb4;\nDROP PROCEDURE {PROC};\nDELIMITER $$\n{assemble(STEPS)}DELIMITER ;\n')
        print('만듦', f)
    sys.exit(1 if bad else 0)


if __name__ == '__main__': main()
