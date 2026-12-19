"""2026-12-19 1차 경계 질문 원문(orig_2026-12-19-p1close.md)을 결정 기록 튜플 칸으로 나눈다 (bellashoes24 계정).
경위·질문 목록은 시스템 SY-80 경위(그룹 첫 결정). 재확인 절은 키 "<번호> 재확인"으로 읽는다.
원문의 추천 줄 "**추천: A.**"은 파서 형식 "**추천 A.**"으로 바꿔 읽는다."""
import os, re, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from q1210 import _entry
_S = open(os.path.join(HERE, 'orig_2026-12-19-p1close.md'), encoding='utf-8').read()
_S = re.sub(r'\*\*추천: ([A-C])\.\*\*', r'**추천 \1.**', _S)
SECS = {m.group(1): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(
    r'^### ((?:SY|PC|PYC|C|DC|IM|AD|OC)-\d+(?: 재확인)?)\. ([^\n]+)\n(.*?)(?=^### |^---|\Z)', _S, re.S | re.M)}
_i = _S.index('**질문 목록**')
_a = _S.index('질문을 낼 때 알린 말(원문)')
CTX = ('경위: 2026-12-19 bellashoes24 계정. ' + _S[_S.index('사용자 "설계'):_a].strip() + '\n\n' + _S[_a:_i].strip() + '\n\n'
       '원문 전체는 `tools/pdfgen/handoff/orig_2026-12-19-p1close.md`.\n\n')
LIST = _S[_i:_S.index('\n---', _i)].strip()
FIRST = 'SY-80'
ANS = {'1': '"a, a, c, c"', '2': '"c, b, a, b, a"', '3': '"a, a, a, a"', '4': '"a, a, a, a, a, a, a"', '5': '"a, a, b, b, b, b"', '6': '"a, a" (추가 질문)'}
def entry(no, target, sel, group, ref, key=None):
    """key: 원문 절 키(없으면 no). 같은 질문으로 함께 기록하는 다른 도메인 번호는 key에 원래 절을 준다."""
    k = key or no
    first = None if no == FIRST else '시스템 SY-80'
    e = _entry(SECS, LIST, CTX, k, target, sel, ANS[group], ref, first)
    return (no,) + e[1:]
def reconfirm(no, sel, ans):
    """재확인 절 (선택지 표, 추천, 추천 이유)"""
    ti, body = SECS[no + ' 재확인']
    from q1210 import _split
    w, opts, rec, rs = _split(body)
    assert opts and rec, no
    return ti, w, opts, rec, rs, sel, ans + (', 추천안' if sel == rec else '')
assert sorted(SECS) == sorted(['SY-80', 'PC-359', 'PYC-220', 'PYC-220 재확인', 'PYC-221', 'PYC-221 재확인', 'C-305', 'C-306', 'PC-360', 'DC-232', 'DC-233',
                                'IM-829', 'IM-830', 'IM-831', 'IM-832', 'IM-833', 'IM-834', 'AD-54', 'IM-835', 'IM-836', 'IM-837', 'IM-838',
                                'C-307', 'PC-361', 'OC-384', 'PYC-222', 'PYC-223', 'PYC-224', 'PYC-225']), sorted(SECS)
def entry_re(no, key, target, ref, sel='A'):
    """재확인 절을 질문으로 쓰는 기록 (결제 'PYC-220 재확인' 같은 번호, 또는 같은 질문으로 함께 기록하는 다른 도메인 번호)."""
    ti, w, opts, rec, rs, s, ans = reconfirm(key, sel, '"a, a" (질문 3·4 재확인)')
    return (no, ti, target, f'경위·질문 목록은 시스템 SY-80 경위. 처음 질문은 {key} 기록(처음 답 C).\n\n[재확인 질문 원문]\n' + w, opts, rec, rs, s, ans, ref)
