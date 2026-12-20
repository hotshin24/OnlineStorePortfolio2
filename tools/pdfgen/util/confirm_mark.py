"""정의서 "확인이 필요한 사항 (결정 필요)" 표의 확정 칸 (2026-12-20 사용자 지시
"확인 끝나고 닫힘이라고 표기한건 확정 칸에 체크 표시하고 항목에 [닫힘]은 삭제해.").
각 data.py의 CONFIRM은 [닫힘]을 그대로 두고(끝났다는 표시), 정의서에는 확정 칸 체크로 바꿔 그린다.
[1차 닫힘]은 2차 이후 몫이 남아 있어 글자를 그대로 두고 체크하지 않는다."""
MARK = '[닫힘]'


def done(a, b):
    return MARK in a or b.lstrip().startswith(MARK)


def txt(s):
    return s.replace(' ' + MARK, '').replace(MARK + ' ', '').replace(MARK, '')


def cell(a, b):
    return '<td class="ck on">☑</td>' if done(a, b) else '<td class="ck">☐</td>'
