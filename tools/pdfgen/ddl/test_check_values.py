# ddl/check_values.py 시험 (공통 명명 정책 실제 반영 2026-12-21 보완: CHECK의 NOT IN 값을 허용값으로 잘못 세지 않게)
# 실행: python3 tools/pdfgen/ddl/test_check_values.py
import os, re, sys, unittest
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import check_values as CV

def R(f):
    with open(f, encoding='utf-8') as h: return h.read()


A = lambda body, col, dom=None: CV.analyze(body, col, dom)


class Simple(unittest.TestCase):
    def test_in(self):  # 단순 IN: 근거이고 전체 열거
        ev, al = A("S_CD IN ('A', 'B')", 'S_CD')
        self.assertEqual(ev, ['A', 'B']); self.assertEqual(al, {'A', 'B'})

    def test_not_in(self):  # 단순 NOT IN: 근거가 아니고 제한도 아님
        ev, al = A("S_CD NOT IN ('A', 'B')", 'S_CD')
        self.assertEqual(ev, []); self.assertIsNone(al)

    def test_not_equal(self):
        self.assertEqual(A("S_CD <> 'X'", 'S_CD'), ([], None))

    def test_equal(self):
        self.assertEqual(A("S_CD = 'X'", 'S_CD'), (['X'], {'X'}))

    def test_in_and_not_in(self):  # IN과 NOT IN이 함께: IN 값만 근거, 상한은 IN 쪽
        ev, al = A("S_CD IN ('A', 'B', 'C') AND S_CD NOT IN ('C')", 'S_CD')
        self.assertEqual(ev, ['A', 'B', 'C']); self.assertEqual(al, {'A', 'B', 'C'})
        ev, al = A("S_CD NOT IN ('C') OR S_CD IN ('A')", 'S_CD')
        self.assertEqual(ev, ['A']); self.assertIsNone(al)

    def test_and_in(self):  # AND로 다른 조건과 합친 IN: 그대로 열거 (NS-101 합쳐진 CHECK)
        ev, al = A("(S_CD IN ('A', 'B')) AND (X_AT IS NULL OR S_CD = 'A')", 'S_CD')
        self.assertEqual(set(ev), {'A', 'B'}); self.assertEqual(al, {'A', 'B'})

    def test_or_in(self):  # OR 양쪽 모두 IN이면 합집합, 한쪽이 다른 컬럼 조건이면 제한 없음
        self.assertEqual(A("S_CD IN ('A') OR S_CD IN ('B')", 'S_CD')[1], {'A', 'B'})
        ev, al = A("S_CD IN ('A') OR X_AT IS NULL", 'S_CD')
        self.assertEqual(ev, ['A']); self.assertIsNone(al)

    def test_conditional_in(self):  # 다른 컬럼과 결합된 조건부 IN: 값은 근거, 전체 열거 아님
        ev, al = A("T_CD IS NULL OR (T_CD = 'ADMIN' AND S_CD IN ('A', 'B'))", 'S_CD')
        self.assertEqual(ev, ['A', 'B']); self.assertIsNone(al)

    def test_conditional_not_in(self):  # 조건부 NOT IN: 근거 아님
        ev, al = A("T_CD <> 'SELF' OR S_CD IS NULL OR S_CD NOT IN ('A', 'B')", 'S_CD')
        self.assertEqual(ev, []); self.assertIsNone(al)

    def test_null(self):  # NULL 조건: IS NULL만이면 NULL 아닌 값은 없음, IS NOT NULL은 제한 없음
        self.assertEqual(A("S_CD IS NULL", 'S_CD'), ([], set()))
        self.assertEqual(A("S_CD IS NOT NULL", 'S_CD'), ([], None))
        self.assertEqual(A("S_CD IS NULL OR S_CD IN ('A')", 'S_CD')[1], {'A'})
        self.assertEqual(A("(S_CD IS NULL) = (X_ID IS NULL)", 'S_CD'), ([], None))

    def test_not(self):  # NOT 안의 긍정 조건은 근거가 아니다
        self.assertEqual(A("NOT (S_CD IN ('A'))", 'S_CD'), ([], None))

    def test_case(self):  # CASE … END IS TRUE: 갈래 결과의 합, ELSE 없으면 막힘
        ev, al = A("(CASE R_CD WHEN 'X' THEN S_CD IN ('A') WHEN 'Y' THEN S_CD = 'B' END) IS TRUE", 'S_CD')
        self.assertEqual(ev, ['A', 'B']); self.assertEqual(al, {'A', 'B'})
        self.assertIsNone(A("(CASE R_CD WHEN 'X' THEN S_CD IN ('A') ELSE S_CD <> 'Z' END) IS TRUE", 'S_CD')[1])
        # 값만 내는 생성 컬럼이면 ELSE의 <> 를 그 값 안에서 계산
        self.assertEqual(A("(CASE R_CD WHEN 'X' THEN S_CD IN ('A') ELSE S_CD <> 'Z' END) IS TRUE", 'S_CD', {'A', 'B', 'Z'})[1], {'A', 'B'})
        # CASE WHEN 조건 안의 = 는 근거
        self.assertEqual(A("(CASE WHEN S_CD = 'Q' THEN X_DT = Y_DT ELSE X_DT > Y_DT END) AND X_AT >= Y_AT", 'S_CD'), (['Q'], None))

    def test_between(self):  # BETWEEN a AND b 의 AND 를 논리 연산으로 읽지 않는다
        self.assertEqual(A("N_QTY BETWEEN 0 AND 10 AND S_CD IN ('A')", 'S_CD'), (['A'], {'A'}))

    def test_generated_domain(self):
        self.assertEqual(CV.generated_domain("CASE WHEN A_ID IS NOT NULL THEN 'A' ELSE 'NONE' END"), {'A', 'NONE'})
        self.assertIsNone(CV.generated_domain("CASE WHEN A_ID IS NOT NULL THEN 'A' END"))
        self.assertIsNone(CV.generated_domain("A_QTY - B_QTY"))


class Repo(unittest.TestCase):
    """저장소 DDL 기준 회귀 (승인된 시드 결과 그대로)."""
    @classmethod
    def setUpClass(cls):
        cls.v6 = R(os.path.join(ROOT, 'db', 'migration', 'V6__mbr.sql'))
        cls.v11 = R(os.path.join(ROOT, 'db', 'migration', 'V11__dlv.sql'))

    def body(self, src, name):
        l = next(x for x in src.split('\n') if x.startswith('  CONSTRAINT ' + name + ' CHECK'))
        return CV.check_body(l)

    def test_withdrawal_reason(self):  # 직권 탈퇴 사유 3개는 ADMIN 갈래의 긍정 IN으로 근거가 되고(그룹 1050), SELF 갈래의 NOT IN은 근거 아님, 전체 열거 아님(CHECK 표시 N)
        ev, al = A(self.body(self.v6, 'CK_MBR_MEMBER_WD_TYPE_RULE'), 'WITHDRAWAL_REASON_CD')
        self.assertEqual(ev, ['ADMIN_TERMS_VIOLATION', 'ADMIN_FRAUD', 'ADMIN_IDENTITY_MISUSE']); self.assertIsNone(al)
        for n in ('CK_MBR_MEMBER_WD_ORDER', 'CK_MBR_MEMBER_REJOIN_CI_MISUSE', 'CK_MBR_MEMBER_WD_REASON_DESC'):
            self.assertIsNone(A(self.body(self.v6, n), 'WITHDRAWAL_REASON_CD')[1], n)

    def test_target_type(self):  # 출고 요청 상품 대상 유형: 생성 컬럼 값 안에서 CASE ELSE <> NONE 을 계산해 전체 열거 (NS-101 ③ CHECK 표시 Y)
        dom = CV.generated_domain(re.search(r"^  TARGET_TYPE_CD [^\n]*? GENERATED ALWAYS AS \((.*?)\) VIRTUAL", self.v11, re.M).group(1))
        ev, al = A(self.body(self.v11, 'CK_DLV_SHIPMENT_REQUEST_ITEM_TARGET_TYPE'), 'TARGET_TYPE_CD', dom)
        self.assertEqual(al, {'ORDER_ITEM', 'ORDER_FREEBIE', 'CLAIM_ITEM', 'NONE'})

    def test_all_checks_parse(self):  # 1차 DDL의 이름 있는 CHECK가 모두 해석된다
        import glob
        n = 0
        for f in sorted(glob.glob(os.path.join(ROOT, 'db', 'migration', 'V*.sql'))):
            for l in R(f).split('\n'):
                if l.startswith('  CONSTRAINT ') and ' CHECK (' in l:
                    b = CV.check_body(l)
                    for c in CV.columns(b): CV.analyze(b, c); n += 1
        self.assertGreater(n, 1000)


if __name__ == '__main__':
    unittest.main(verbosity=1)
