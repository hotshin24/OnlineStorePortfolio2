"""재고 보관 정리(INV_RETENTION_PURGE)를 다시 만든다: 가장 뒤 번호(지금 V39)의 프로시저에서, 뒤에 생긴 표가 재고 예외와 입고 예정을 가리키면 그 행을 남기는 조건을 더한다.
조건은 V 파일의 외래 키에서 읽는다. 하나라도 빠지면 5년 지난 행을 지우다 외래 키에 걸려(1451) 작업 전체가 실패한다.
사용: python3 tools/pdfgen/ddl/next/inv_retention.py --check | <출력 V 파일>   (--check는 지금 V 파일의 프로시저에 빠진 조건이 있으면 멈춤)"""
import glob, os, re, sys
R = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))); MIG = os.path.join(R, 'db', 'migration')
FILES = sorted(glob.glob(os.path.join(MIG, 'V*.sql')), key=lambda p: int(re.match(r'V(\d+)', os.path.basename(p))[1]))
PROC = 'INV_RETENTION_PURGE_RUN'
TARGET = {'INV_STOCK_EXCEPTION': ('STOCK_EXCEPTION_ID', 'e', '           AND ', '         ORDER BY e.STOCK_EXCEPTION_ID LIMIT 1000;'),
          'INV_INBOUND_PLAN': ('INBOUND_PLAN_ID', 'p', '           AND ', '         ORDER BY p.INBOUND_PLAN_ID LIMIT 1000;')}

def refs():
    out = {t: set() for t in TARGET}
    for f in FILES:
        s = re.sub(r'(?m)^\s*--.*$', '', open(f, encoding='utf-8').read())
        for child, body in re.findall(r'ALTER TABLE (\w+)\s+(ADD [^;]*?REFERENCES[^;]*);', s) + re.findall(r'CREATE TABLE (\w+) \((.*?)\n\)', s, flags=re.S):
            for cols, parent, pcols in re.findall(r'FOREIGN KEY \(([^)]+)\) REFERENCES (\w+) \(([^)]+)\)', body):
                if parent in TARGET: out[parent].add((child, cols.split(',')[0].strip()))
    return out

def latest(skip=None):
    """가장 뒤 번호의 프로시저가 바탕이다. 만들 파일 자신은 건너뛴다"""
    for f in reversed(FILES):
        if os.path.basename(f) == skip: continue
        m = re.search(r'CREATE PROCEDURE ' + PROC + r'\(.*?\nEND\$\$', open(f, encoding='utf-8').read(), flags=re.S)
        if m: return os.path.basename(f), m[0]

def missing(body):
    out = []
    for parent, rs in refs().items():
        key, a = TARGET[parent][:2]
        for child, col in sorted(rs):
            if not re.search(r'FROM ' + child + r' (\w+) WHERE \1\.' + col + r' = ' + a + r'\.' + key + r'\)', body): out.append((parent, child, col))
    return out

def main():
    name, body = latest(None if sys.argv[1] == '--check' else os.path.basename(sys.argv[1])); miss = missing(body)
    if sys.argv[1] == '--check':
        for m in miss: print('빠진 조건:', *m)
        print(f'{name}: 가리키는 칸 {sum(len(v) for v in refs().values())}개, 빠진 조건 {len(miss)}개'); sys.exit(1 if miss else 0)
    for parent, child, col in miss:
        key, a, pre, end = TARGET[parent]; assert body.count(end) == 1, end
        body = body.replace(end, f'{pre}NOT EXISTS (SELECT 1 FROM {child} z WHERE z.{col} = {a}.{key})\n{end}')
    assert miss and not missing(body)
    v = re.match(r'V\d+', os.path.basename(sys.argv[1]))[0]
    open(sys.argv[1], 'w', encoding='utf-8').write(f"""-- {os.path.basename(sys.argv[1])}: 재고 보관 정리가 뒤에 생긴 표가 가리키는 재고 예외와 입고 예정을 남긴다
-- tools/pdfgen/ddl/next/inv_retention.py가 앞 프로시저와 외래 키 목록에서 만든다. 손으로 고치지 않는다.
-- 근거: BT-76 A(가리키는 행이 있으면 남긴다). 조건이 빠지면 5년 지난 입고 예정을 지우다 외래 키에 걸려 작업 전체가 실패한다

SET NAMES utf8mb4;
DROP PROCEDURE {PROC};
DELIMITER $$
{body}
DELIMITER ;
"""); print(v, '더한 조건', len(miss)); [print(' ', *m) for m in miss]

if __name__ == '__main__': main()
