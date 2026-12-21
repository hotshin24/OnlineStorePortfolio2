# util/mysql.py 정렬 보존 예외 시험 (공통 명명 정책 실제 반영 2026-12-21 보완: 예외를 (테이블, 컬럼) 짝으로)
# 실행: python3 tools/pdfgen/util/test_mysql_collation.py
import os, re, sys, json, glob, unittest
HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import mysql as M

B = M.binary_collation


class Keep(unittest.TestCase):
    def test_approved_pair(self):  # 승인된 테이블·컬럼 짝 → 예외 적용
        self.assertTrue(B('PG_RESULT_CODE_RAW_VAL', 'VARCHAR(50)', 'PAY_PAYMENT_PROCESSING'))   # 이름 규칙대로면 기본 정렬, 예외로 bin 유지
        self.assertFalse(B('MASKED_CARD_NO', 'VARCHAR(30)', 'PAY_PAYMENT_METHOD_DETAIL'))      # 이름 규칙대로면 _NO 라 bin, 예외로 기본 정렬 유지
        self.assertFalse(B('REPRESENTATIVE_PHONE_NO', 'VARCHAR(20)', 'SCM_WAREHOUSE'))

    def test_other_table_same_name(self):  # 다른 테이블의 같은 컬럼 이름 → 예외 미적용 (이름 규칙)
        self.assertFalse(B('PG_RESULT_CODE_RAW_VAL', 'VARCHAR(50)', 'PAY_PG_API_LOG'))
        self.assertTrue(B('MASKED_CARD_NO', 'VARCHAR(30)', 'PAY_SOMETHING_ELSE'))
        self.assertTrue(B('REPRESENTATIVE_PHONE_NO', 'VARCHAR(20)', 'SYS_EXTERNAL_VENDOR'))

    def test_unapproved_column(self):  # 승인되지 않은 컬럼 → 기존 이름 규칙
        self.assertTrue(B('ORDER_NO', 'VARCHAR(15)', 'ORD_ORDER'))
        self.assertFalse(B('MEMBER_NM', 'VARCHAR(50)', 'MBR_MEMBER'))
        self.assertFalse(B('USE_YN', 'CHAR(1)', 'MBR_MEMBER'))

    def test_table_required_for_kept_names(self):  # 테이블 없이 예외 컬럼 이름을 판정하면 멈춘다 (이름만으로 예외가 퍼지지 않게)
        with self.assertRaises(AssertionError): B('MASKED_CARD_NO', 'VARCHAR(30)')
        self.assertTrue(B('ORDER_NO', 'VARCHAR(15)'))  # 예외 아닌 이름은 테이블 없이도 된다

    def test_list_matches_approved(self):  # 예외 14개 = 승인 목록 "보존할 정렬" 14행, 값(bin 유지 / 기본 유지)도 같음
        p = os.path.join(ROOT, 'docs', 'db', 'naming', 'approved_changes.json')
        d = json.load(open(p, encoding='utf-8'))
        rows = [r for r in (d['approved'] if isinstance(d, dict) else d) if r.get('보존할 정렬')]
        want = {(r['확정 테이블명'], r['확정 컬럼명']): r['보존할 정렬'].startswith('utf8mb4_bin') for r in rows}
        self.assertEqual(len(want), 14); self.assertEqual(M.COLLATION_KEEP, want)

    def test_ddl_collation(self):  # 저장소 DDL의 14개 칸 정렬이 예외 값과 같다 (실제 정렬 변경 0)
        txt = ''
        for f in sorted(glob.glob(os.path.join(ROOT, 'db', 'migration', 'V*.sql'))):
            with open(f, encoding='utf-8') as h: txt += h.read()
        for (t, c), keep in M.COLLATION_KEEP.items():
            body = re.search(r'CREATE TABLE ' + t + r' \((.*?)\n\) ENGINE', txt, re.S).group(1)
            line = re.search(r'^  ' + c + r' [^\n]*', body, re.M).group(0)
            self.assertEqual('COLLATE utf8mb4_bin' in line, keep, (t, c))


if __name__ == '__main__':
    unittest.main(verbosity=1)
