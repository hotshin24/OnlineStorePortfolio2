"""확정된 이름으로 바뀐 옛 테이블·컬럼 이름이 지금 문서와 원본에 남았는지 찾는다.

python3 tools/pdfgen/ledger/oldnames.py <pdf2txt 실행 파일> <임시 폴더>  → docs/문서관리/옛이름_검사.tsv
- 옛 이름: 승인 목록(docs/db/naming/approved_changes.json)에서 바뀌었고, 지금 db/migration 어디에도 없는 이름.
  다른 표에서 아직 쓰는 이름은 뺀다(그래서 표마다 다른 이름은 놓칠 수 있다).
- 대상: 대장의 갈래가 "현재"인 PDF와 tools/pdfgen의 원본. 결정 기록과 원문(orig, *_review, handoff)은 뺀다.
- 이름 변경은 1차 표만 승인받았다. 2~4차 표가 자기 칸에 쓰는 같은 이름은 아직 맞는 이름이므로 고치지 않는다. 1차 표나 그 칸을 가리키는 곳만 고친다.
- PDF에서 줄이 나뉜 이름은 놓칠 수 있다. 0개가 "없음"을 뜻하지는 않는다.
"""
import collections, glob, json, os, re, subprocess, sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '../../..'))
os.chdir(ROOT)
tool, tmp = sys.argv[1:3]
os.makedirs(tmp, exist_ok=True)
word = re.compile(r'(?<![A-Z0-9_])[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+(?![A-Z0-9_])')
now = set(word.findall(''.join(open(f, encoding='utf-8').read() for f in glob.glob('db/migration/*.sql'))))
new = {}
for r in json.load(open('docs/db/naming/approved_changes.json', encoding='utf-8'))['approved']:
    for a, b in (('현재 테이블명', '확정 테이블명'), ('현재 컬럼명', '확정 컬럼명')):
        if r[a] and r[b] and r[a] != r[b] and r[a] not in now and '_' in r[a]:
            new.setdefault(r[a], set()).add(r[b])
rows = []


def scan(name, text, who, kind):
    c = collections.Counter(w for w in word.findall(text) if w in new)
    if c:
        rows.append([kind, name, who, str(sum(c.values())), ', '.join(f'{k}→{"/".join(sorted(new[k]))}({n})' for k, n in c.most_common(12))])


for l in open('docs/문서관리/PDF_관리대장.tsv', encoding='utf-8').read().split('\n')[1:]:
    f = l.split('\t')
    if len(f) < 8 or f[2] != '현재' or not os.path.exists(f[0]):
        continue
    out = os.path.join(tmp, 'x.txt')
    if os.path.exists(out):
        os.remove(out)
    subprocess.run([tool, f[0], out], capture_output=True)
    scan(f[0], re.sub(r'_\s*\n\s*', '_', open(out, encoding='utf-8').read()) if os.path.exists(out) else '', f[6], 'PDF')
skip = re.compile(r'/orig/|review|/naming/|/handoff/|_decision/|/decision|decision_change|col_record|/ledger/|/ddl/|/impl/|/dbms/|/dgrp/|/scope/')
for f in sorted(set(glob.glob('tools/pdfgen/**/*.py', recursive=True) + glob.glob('tools/pdfgen/**/*.html', recursive=True))):
    if not skip.search(f):
        scan(f, open(f, encoding='utf-8').read(), '-', '원본')
open('docs/문서관리/옛이름_검사.tsv', 'w', encoding='utf-8').write('\n'.join('\t'.join(r) for r in [['종류', '파일', '담당', '횟수', '옛 이름→확정 이름(횟수)']] + rows) + '\n')
print('옛 이름', len(new), '| 남은 PDF', sum(r[0] == 'PDF' for r in rows), '| 남은 원본', sum(r[0] == '원본' for r in rows))
for r in rows:
    print(r[0], r[2], r[3], r[1].replace('docs/pdf/', '').replace('tools/pdfgen/', ''), '|', r[4][:110])
