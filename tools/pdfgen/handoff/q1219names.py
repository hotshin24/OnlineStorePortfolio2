"""2026-12-19 1차 물리명 8건 맞추기(21-6 재확인) 원문을 결정 기록 튜플 칸으로 나눈다 (bellashoes24 계정).
원문 전체는 orig_2026-12-19-names.md. 질문은 하나이고 도메인마다 번호를 매겨 바뀐 몫만 적는다. 경위는 상품 PC-362."""
import os, re
_S = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'orig_2026-12-19-names.md'), encoding='utf-8').read()
_Q = _S[_S.index('### 21-6 재확인'):]
_OPTS = [tuple(x.strip() for x in l.strip('|').split('|')) for l in _Q.split('\n') if re.match(r'\| [ABC] \|', l)]
assert [o[0] for o in _OPTS] == ['A', 'B', 'C'] and all(len(o) == 4 for o in _OPTS)
_RS = re.search(r'\*\*추천: B\.\*\* ([^\n]+)', _Q).group(1)
_ROWS = {l.split('|')[1].strip(): '; '.join(x.strip() for x in l.strip('|').split('|')[1:]) for l in _Q.split('\n') if re.match(r'\| [①-⑧] \|', l)}
assert len(_ROWS) == 8
_CTX = ('경위: 1차 경계 질문(시스템 SY-80 경위) 질문 21-6에 사용자가 "b"(추천은 A)로 답해, 맞추는 방향을 다시 물었다. 재확인 답 "a"(추천은 B). '
        '사용자 "물리명 8건 정리하자"로 기능 작업과 나눈 한 작업으로 반영했다. 질문 원문 전체는 `tools/pdfgen/handoff/orig_2026-12-19-names.md`.\n\n[처음 질문 원문]\n'
        + re.sub(r'\n\| 안 \|.*?\n\n', '\n\n', _S[_S.index('**무엇을 정하나:**'):_S.index('답: "b"')], flags=re.S).strip()
        + '\n\n[재확인 앞에 알린 말 원문]\n' + _S[_S.index('재확인 앞에 알린 말(원문): ') + len('재확인 앞에 알린 말(원문): '):_S.index('### 21-6 재확인')].strip())
_COMMON = '\n\n모든 줄에 공통으로 걸리는 점:\n' + '\n'.join(l for l in _Q.split('\n') if l.startswith('- '))
FIRST = 'PC-362'
def entry(no, rows, target, ref):
    """rows: 이 도메인이 바뀌는 표의 줄 기호(①~⑧)"""
    w = (_CTX if no == FIRST else '경위와 처음 질문은 상품 PC-362 경위.') + '\n\n[재확인 질문 원문, 이 도메인에 걸리는 줄: 바뀌기 전 이름; 제안 방향; 바뀌는 곳; 걸리는 점]\n' + '\n'.join(f'{k} {_ROWS[k]}' for k in rows) + _COMMON
    return (no, '1차 물리명을 한쪽으로 맞추는 방향 (21-6 재확인)', target, w, _OPTS, 'B', _RS, 'A', '"a" (추천은 B)', ref)
