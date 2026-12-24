# AI 결정 목록 (운영 기반 묶음 결정 기록의 AI 부). 원문은 7번 세션의 ai/decision.txt가 단일 출처이고 결정별 PDF는 docs/pdf/결정/AI결정/에 있다.
# 여기서는 DB 구조를 정한 결정(AI-75~AI-96, AI-101, AI-102)의 제목·답·까닭만 표로 옮긴다. 사용: python3 col_review.py <출력.html>
import os, re, sys, html
H = os.path.dirname(os.path.abspath(__file__))
C = []
for b in re.split(r'^@@', open(os.path.join(H, '..', 'ai', 'decision.txt'), encoding='utf-8').read(), flags=re.M)[1:]:
    no = b.split('\n', 1)[0].strip(); m = re.fullmatch(r'AI-(\d+)(?:-\d+)?', no)
    if not m or not 75 <= int(m.group(1)) <= 102: continue
    f = {}
    for x in re.split(r'^#', b, flags=re.M)[1:]:
        k, _, v = x.partition(' ') if ' ' in x.split('\n')[0] else x.partition('\n')
        f.setdefault(k.strip(), []).append(v.strip())
    sel = f['choice'][0]; opt = next((o for o in f.get('opt', []) if o.split('\n')[0].strip() == sel[0]), '')
    C.append((no, f['title'][0], f.get('target', [''])[0], sel, ' '.join(opt.split('\n')[1:2]) + (' (답에서 전체 한도를 $10으로 바꿈)' if no == 'AI-92' else '')))
# 결정 원문에 아직 옮기지 않은 답 (원문 ai/orig/35_AI96-102답.md). decision.txt에 생기면 그쪽을 쓴다
LATE = [('AI-96', '새 에이전트 이름 5개를 DB 값 목록에 더할지', '`SYS_AI_AGENT_VERSION`, `SYS_AI_CONVERSATION`, 공통코드 `AI_AGENT`', 'A', '더함: `VOICE_SHOPPING`, `IMAGE_PRODUCT_FINDER`, `STYLIST`, `BUSINESS_SIMULATOR`, `OPERATIONS_MEETING`'),
        ('AI-101', '고객 사진을 보관할지', '새 테이블과 칸 없음', 'A', '저장하지 않음 (DB, 파일, 로그 모두)'),
        ('AI-102', '운영 회의실의 모델 호출 상한', '설정 버전의 `MODEL_CALL_LIMIT_CNT`', 'A', '운영 회의실만 재시도를 포함해 12번. 시간, 토큰, 비용 한도는 그대로')]
C += [r for r in LATE if r[0] not in {c[0] for c in C}]
assert len(C) >= 20, len(C)
CSS = ".ail h1{font-size:15pt;font-weight:400}.ail table{border-collapse:collapse;width:100%;table-layout:fixed}.ail th,.ail td{border:1px solid #bbb;padding:3px 6px;text-align:left;vertical-align:top;overflow-wrap:anywhere;font-size:8.5pt}.ail th{background:#eef2f7}.ail tr{break-inside:avoid}.ail code{font-family:Monaco,monospace;font-size:7.5pt;overflow-wrap:anywhere}"
def il(s): return ''.join(f'<code>{html.escape(x)}</code>' if i % 2 else html.escape(x) for i, x in enumerate(s.replace('**', '').split('`')))
if __name__ == '__main__':
    b = ('<div class="ail"><h1>AI 결정 목록 (AI-75 ~ AI-102)</h1><p>질문 원문, 선택지, 장단점은 <code>docs/pdf/결정/AI결정/</code>의 결정별 PDF에 있다. 칸 하나하나의 승인은 AI-94이고 이름은 명명 결정 NS-116이다.</p>'
         '<table><colgroup><col style="width:9%"><col style="width:27%"><col style="width:22%"><col style="width:6%"><col></colgroup><tr><th>번호</th><th>질문</th><th>대상</th><th>답</th><th>고른 안</th></tr>'
         + ''.join(f'<tr><td class="n">{n}</td><td>{il(t)}</td><td>{il(g)}</td><td class="n">{il(s)}</td><td>{il(o)}</td></tr>' for n, t, g, s, o in C) + '</table></div>')
    open(sys.argv[1], 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>AI 결정 목록</title><style>{CSS}</style></head><body>{b}</body></html>')
    print(len(C))
