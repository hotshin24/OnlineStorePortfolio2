# 축별 정리본(axes/<도메인>.py)의 CHG(결정 뒤 바뀐 내용)를 읽는다. 결정 PDF의 첫 쪽 변경 안내가 같은 기록을 쓴다 (2026-12-25).
import ast, os

def load(dom):
    p = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'axes', dom + '.py')
    for n in ast.parse(open(p, encoding='utf-8').read()).body:
        if isinstance(n, ast.Assign) and getattr(n.targets[0], 'id', '') == 'CHG':
            return ast.literal_eval(n.value)
    raise SystemExit(f'CHG 없음: {p}')
