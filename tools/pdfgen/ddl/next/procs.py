"""10년 삭제 말고 다른 1차 정리 프로시저에 뒤 차수의 문장을 더한다 (주인 2번). 1차 파일의 프로시저 전체를 떠서 정한 자리 바로 앞에 끼운다.
사용: python3 tools/pdfgen/ddl/next/procs.py [--out]   검사만 하거나 FILES의 V 파일을 다시 만든다. 1차 프로시저가 바뀌면 다시 만들어야 하고, 검사가 저장소 파일과 다르다고 알린다"""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE); sys.path.insert(0, os.path.dirname(HERE))
import purge as P
D = P.DLV2
# (V 파일, 머리말, 앞에 둘 SQL, [(1차 파일, 프로시저, [(자리, 끼울 문장, 이름)], [(찾을 글, 바꿀 글)])])
FILES = [
    ('V52__dlv_phase2_purge.sql', '배송 2차의 개인정보 파기와 취소된 회수 요청 5년 삭제 (DC-257 A, DC-258 A, DC-173 A), 배송 2차 정책값 4개 (DC-19 A, CM-39 A)',
     open(os.path.join(HERE, 'pol_V52.sql'), encoding='utf-8').read(), [
        ('V17__ord_batch_events.sql', 'ORD_PII_PURGE_RUN', [(D.PII_SLOT, D.PII_SQL, '2차 회수의 개인정보')], []),
        ('V26__purge_batch_events.sql', 'DLV_CANCELED_REQUEST_PURGE_RUN', [(D.CANCEL_SLOT, D.CANCEL_SQL, '2차 취소된 회수 요청')], [D.CANCEL_RESULT]),
    ]),
]


def proc(f, name):
    s = open(os.path.join(P.MIG, f), encoding='utf-8').read()
    m = re.search(r'CREATE PROCEDURE ' + name + r'\(.*?\nEND\$\$\n', s, re.S); assert m, (f, name); return m[0]


def build(file, head, pre, parts):
    out = [f'-- {file}: {head}\n-- tools/pdfgen/ddl/next/procs.py가 1차 프로시저에 문장을 끼워 만든다. 손으로 고치지 않는다 (주인 2번, 문장은 8번).\n\nSET NAMES utf8mb4;\n{pre.strip()}\n']
    for f, name, adds, subs in parts:
        s = proc(f, name)
        for slot, sql, nm in adds:
            assert s.count(slot) == 1, (name, '끼울 자리가 하나가 아님', s.count(slot))
            s = s.replace(slot, f'    -- [{nm}]\n{sql.strip(chr(10))}\n{slot}')
        for a, b in subs:
            i = s.rindex(a); s = s[:i] + b + s[i + len(a):]
        out.append(f'-- {f}의 {name}에 더함\nDROP PROCEDURE {name};\nDELIMITER $$\n{s}DELIMITER ;\n')
    return '\n'.join(out)


if __name__ == '__main__':
    bad = 0
    for x in FILES:
        t = build(*x); p = os.path.join(P.MIG, x[0])
        if '--out' in sys.argv: open(p, 'w', encoding='utf-8').write(t); print('만듦', x[0]); continue
        same = os.path.exists(p) and open(p, encoding='utf-8').read() == t; bad += not same; print('○' if same else '✗ 저장소와 다름', x[0])
    sys.exit(1 if bad else 0)
