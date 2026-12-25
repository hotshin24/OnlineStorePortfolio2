"""purge.py 시험 (DB 없음): 단계를 하나씩 빼면 검사가 실패하는지, 1차만 있으면 문제가 없는지. 사용: python3 tools/pdfgen/ddl/next/test_purge.py"""
import glob, os, shutil, sys, tempfile
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import purge as P
fail = 0
def say(n, ok, more=''):
    global fail; fail += not ok; print('○' if ok else '✗', n, '' if ok else more)
d = tempfile.mkdtemp()
for f in glob.glob(os.path.join(P.MIG, 'V*__*.sql')):
    if not os.path.basename(f).startswith('._') and P.N.vno(f) < 50: shutil.copy(f, d)
bad, gone = P.check([], d, {}, []); say('1차 파일만 있으면 더할 단계가 없다', not bad and len(gone) >= 25, bad)
say('단계가 없으면 V26의 프로시저와 글자까지 같다', P.assemble([], d) == P.base(d))
open(os.path.join(d, 'V50__t.sql'), 'w').write('CREATE TABLE PRM_T (\n  T_ID BIGINT NOT NULL,\n  ORDER_ITEM_ID BIGINT NOT NULL,\n  CONSTRAINT PK_PRM_T PRIMARY KEY (T_ID)\n) ENGINE=InnoDB;\nALTER TABLE PRM_T ADD CONSTRAINT FK_PRM_T_ORDER_ITEM_ID FOREIGN KEY (ORDER_ITEM_ID) REFERENCES ORD_ORDER_ITEM (ORDER_ITEM_ID);\n')
say('주문 상품을 가리키는 새 테이블이 생기면 빠진 단계를 찾는다', P.check([], d, {}, [])[0] == ['빠진 단계: PRM_T가 지우는 테이블 ORD_ORDER_ITEM를 가리킴'], P.check([], d, {}, [])[0])
open(os.path.join(d, 'V49__t.sql'), 'w').write(P.base(d))
try: P.base(d); stop = False
except AssertionError: stop = True
say('1차의 뒤 파일이 같은 프로시저를 다시 정의하면 옛 바탕으로 만들지 않고 멈춘다', stop); os.remove(os.path.join(d, 'V49__t.sql'))
st = [('시험', 'BEFORE_ORDER', '2차', '시험', '  DELETE x FROM PRM_T x JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = x.ORDER_ITEM_ID WHERE i.ORDER_ID = p_order;')]
s = P.assemble(st, d); say('지우는 단계를 넣으면 통과하고, 주문 상품보다 먼저 지운다', not P.check(st, d, {}, [])[0] and s.index('PRM_T') < s.index('DELETE FROM ORD_ORDER_ITEM WHERE'))
sk = [('시험', 'SKIP', '2차', '시험', '  IF EXISTS (SELECT 1 FROM PRM_T x JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = x.ORDER_ITEM_ID WHERE i.ORDER_ID = p_order) THEN LEAVE one; END IF;')]
say('건너뛰는 조건은 막는 참조를 적어야만 통과한다', bool(P.check(sk, d, {}, [])[0]) and not P.check(sk, d, {}, [], {'시험': {('PRM_T', 'ORD_ORDER_ITEM')}})[0])
say('값으로 가리키는 표도 REFS에 적으면 찾는다', any('SYS_CODE' in b for b in P.check(st, d, {}, [('PRM_T', 'ORD_ORDER'), ('SYS_CODE', 'ORD_ORDER')])[0]))
say('필요한 작업 행이 없으면 실패하고, 있으면 통과한다', any('NO_JOB' in b for b in P.check([st[0] + (('NO_JOB',),)], d, {}, [])[0]) and not P.check([st[0] + (('ORD_TEN_YEAR_PURGE',),)], d, {}, [])[0])
shutil.rmtree(d)
known = lambda b: any(b.startswith(f'빠진 단계: {t}가 ') for t in P.WAITING)
bad, _g = P.check(P.STEPS); new = [b for b in bad if not known(b)]; say(f'기다리는 표({len(P.WAITING)}개) 말고는 단계에 문제가 없다', not new, new)
for t in P.WAITING: say(f'기다리는 표 {t}는 아직 실패로 알린다', any(b.startswith(f'빠진 단계: {t}가 ') for b in bad), 'WAITING에서 지울 것')
for i, x in enumerate(P.STEPS):
    if x[0] in P.STATE_ONLY: continue
    say(f'단계 "{x[0]}"를 빼면 실패한다', bool([b for b in P.check(P.STEPS[:i] + P.STEPS[i + 1:])[0] if not known(b)]), '빼도 통과함: 이 단계의 참조를 REFS에 적는다')
print('실패', fail); sys.exit(1 if fail else 0)
