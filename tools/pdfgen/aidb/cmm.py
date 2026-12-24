# AI 공통코드 (SYS_CODE) PDF용 HTML과 code_ids_ai.json. 그룹·값·번호의 단일 출처는 aidb/data.py이고 시드 V29(ddl/codes.py ai_files)와 같은 번호다.
# 사용: python3 cmm.py <출력 폴더> <회원 code_ids.json> <common> ... (앞 도메인 번호 파일 모두, 겹침 검사와 재사용 그룹 번호에 쓴다)
import sys, os, re, html, json
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H); sys.path.insert(0, os.path.join(H, '..', 'util'))
from data import T, G, GID, CODEID, GROUP_NM, POLICY, ADDED, GROUP_OF, GROUP_OF_TABLE, REUSE, AI_FIRST_G, AI_LAST_G, AI_FIRST_C, AI_LAST_C
import policy_range as PR
OUT = sys.argv[1]; J = [json.load(open(p, encoding='utf-8')) for p in sys.argv[2:]]
grp = {k: v for j in J for k, v in (j['groups'] if 'groups' in j else j).items() if isinstance(v, dict) and 'gid' in v}
nums = {x for j in J for x in map(int, re.findall(r'\b\d{4,6}\b', json.dumps(j)))}
assert not [x for x in nums if AI_FIRST_C <= x <= AI_LAST_C or AI_FIRST_G <= x <= AI_LAST_G], '다른 도메인 번호가 AI 블록과 겹침'
uses = {}
for t in T:
    for _g, cs in t['cols']:
        for c in cs:
            g = GROUP_OF_TABLE.get((t['t'], c[0])) or GROUP_OF.get(c[0])
            if g: uses.setdefault(g, []).append(f"`{t['t']}.{c[0]}`")
def il(s):
    p = html.escape(str(s)).split('`'); return ''.join(f'<code>{x.replace("_", "_<wbr>").replace(".", ".<wbr>")}</code>' if i % 2 else x for i, x in enumerate(p))
def pn(p): return html.escape(p).replace('_', '_<wbr>')
CSS = open(os.path.join(H, '..', 'prd', 'style.css'), encoding='utf-8').read()
b = ('<h1>공통코드 (SYS_CODE) — AI 코드</h1><div class="meta">자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 2026-12-24 · AI 결정 AI-75~AI-96 기준 · 시드 <code>V29__code_ai.sql</code></div>'
     f'<div class="box">새 코드 그룹 {len(G)}개, 정책 그룹 1개, 값 {sum(map(len, G.values()))}개, 정책값 {len(POLICY)}개. 기존 그룹에 더한 값 {sum(map(len, ADDED.values()))}개. 다시 쓰는 그룹: 판매 채널, 관리자 권한 동작, 행위자 유형.<br>'
     f'그룹 번호 {AI_FIRST_G}~{max(GID.values())} (자리 {AI_LAST_G}까지), 값 번호 {AI_FIRST_C}~{max(CODEID.values())} (자리 {AI_LAST_C}까지).</div>')
TH = '<table style="table-layout:fixed"><colgroup><col style="width:9%"><col style="width:26%"><col style="width:20%"><col style="width:22%"><col style="width:23%"></colgroup><tr><th>CODE_ID (코드 ID)</th><th>코드</th><th>한글 이름</th><th>영문 이름</th><th>설명</th></tr>'
def rows(g, vs): return ''.join(f'<tr><td class="n">{CODEID[(g, v[0])]}</td><td class="p">{pn(v[0])}</td><td>{il(v[1])}</td><td>{il(v[2])}</td><td>{il(v[3])}</td></tr>' for v in vs)
b += '<h2>1. AI 코드 그룹</h2>'
for g, vs in G.items(): b += f'<h3>{GID[g]} · {g} — {GROUP_NM[g][0]}</h3><div class="meta">쓰는 칸: {il(", ".join(uses[g]))}</div>' + TH + rows(g, vs) + '</table>'
b += ('<h2>2. AI 정책 그룹</h2><div class="box">하루 비용은 2026-12-24에 확정한 처음 값이고 시험 뒤 조정한다. 화면에서는 허용 범위 안에서만 고친다. 보관 기간 2개는 화면에서 고칠 수 없고 Flyway로만 바꾼다. 27일까지의 전체 유료 한도 $10은 이 값이 아니라 호출 허가와 업체 지출 한도로 지킨다 (AI-92).</div>'
      '<table style="table-layout:fixed"><colgroup><col style="width:8%"><col style="width:23%"><col style="width:18%"><col style="width:6%"><col style="width:7%"><col style="width:9%"><col style="width:9%"><col style="width:20%"></colgroup><tr><th>CODE_ID (코드 ID)</th><th>정책 키</th><th>한글 이름</th><th>값</th><th>단위</th><th>허용 범위</th><th>화면 수정</th><th>설명 (근거)</th></tr>')
for k, ko, en, v, u, ty, ba, de in POLICY:
    a, z = PR.rng('AI_POLICY', k)
    b += f'<tr><td class="n">{CODEID[("AI_POLICY", k)]}</td><td class="p">{pn(k)}</td><td>{il(ko)}</td><td class="n">{v}</td><td class="n">{u}</td><td class="n">{f"{a} ~ {z}" if z != "" else "-"}</td><td class="n">{"됨" if PR.edit_yn("AI_POLICY", k) == "Y" else "안 됨"}</td><td>{il(de)} ({ba})</td></tr>'
b += '</table><h2>3. 기존 그룹에 더한 값</h2>'
for g, vs in ADDED.items(): b += f'<h3>{grp[g]["gid"]} · {g}</h3>' + TH + rows(g, vs) + '</table>'
open(os.path.join(OUT, 'cmm.html'), 'w', encoding='utf-8').write(f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>SYS_CODE AI 코드</title><style>{CSS}</style></head><body>{b}</body></html>')
json.dump({'groups': {g: {'gid': GID[g], 'codes': {k[1]: i for k, i in CODEID.items() if k[0] == g}} for g in GID}, 'reuse': {g: grp[g]['codes'] for g in REUSE.values()}}, open(os.path.join(OUT, 'code_ids_ai.json'), 'w', encoding='utf-8'), ensure_ascii=False)
print('groups', len(GID), 'values', len(CODEID))
import sys as _s, os as _o; _s.path.insert(0, _o.path.join(_o.path.dirname(_o.path.abspath(__file__)), '..', 'util')); import build_state as _bs; _bs.codes_file(os.path.join(OUT, 'cmm.html'))  # DB에 들어 있는 값 수 (2026-12-25)
