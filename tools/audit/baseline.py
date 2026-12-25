"""SchemaCheckTest가 찍은 SCHEMA 줄로 기준 파일을 만든다. 사용: baseline.py <TEST-com.shop.system.SchemaCheckTest.xml> <시험한 커밋>
기준은 저장소의 V 파일만 넣은 빈 MySQL의 구조다. V 파일을 바꾼 커밋마다 다시 만든다. 낡았으면 서버가 "견주지 못함"으로 적는다"""
import html, os, re, sys
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../backend/src/main/resources/schema/baseline.tsv')
s = open(sys.argv[1], encoding='utf-8').read(); s = '\n'.join(re.findall(r'<!\[CDATA\[(.*?)\]\]>', s, re.S)) or html.unescape(s)
rows = sorted({m for m in re.findall(r'^SCHEMA\t(\S+ [^\t\n]+\t.*)$', s, re.M)}); kinds = {k: sum(r.startswith(k + ' ') for r in rows) for k in ('TABLE', 'COLUMN', 'INDEX', 'FK', 'CHECK', 'PARTITION', 'ROUTINE', 'EVENT', 'TRIGGER', 'FLYWAY')}
assert re.fullmatch('[0-9a-f]{40}', sys.argv[2]) and kinds['TABLE'] > 90 and kinds['COLUMN'] > 2900 and len({r.split('\t')[0] for r in rows}) == len(rows), kinds
open(OUT, 'w', encoding='utf-8').write('# ' + sys.argv[2] + '\n' + '\n'.join(rows) + '\n'); print(kinds, '→', os.path.normpath(OUT), os.path.getsize(OUT) // 1024, 'KB')
