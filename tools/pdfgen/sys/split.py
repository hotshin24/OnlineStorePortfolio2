# 시스템 결정 기록을 결정 하나당 HTML 하나로 만든다 (dlv/split.py와 같은 방식, 2026-12-05 사용자 "시스템은 결정폴더에 아무것도 없어.").
# 데이터와 본문은 col_review.py의 C와 one()에 있다. 전체 묶음은 col_review.py가 따로 만든다(시스템_컬럼검토_결정.pdf).
# 사용: python3 split.py <출력폴더>  → <출력폴더>/시스템결정_SY-NN_<제목>.html (결정 수만큼)과 목록 names.txt
#       각 HTML을 Chrome headless로 PDF → docs/pdf/결정/운영기반결정/
import os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from col_review import C, CSS, il, one


def fname(no, title):
    return f"시스템결정_SY-{int(no[3:]):02d}_{re.sub(r'[^0-9A-Za-z가-힣]', '', title)}"


def main(out):
    os.makedirs(out, exist_ok=True)
    names = []
    for c in C:
        no, ti = c[0], c[1]
        grp = c[8].split(' 답 ')[0]  # 반영 칸 앞의 "그룹 n" 또는 "추가 질문 (SY-27·SY-28)"
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 시스템 도메인 결정 · {grp} · {"2026-12-19" if int(no[3:]) >= 80 else "2026-12-17" if int(no[3:]) >= 79 else "2026-12-16" if int(no[3:]) >= 78 else "2026-12-13" if int(no[3:]) >= 68 else "2026-12-12" if int(no[3:]) >= 62 else "2026-12-10" if int(no[3:]) >= 56 else "2026-12-07" if int(no[3:]) >= 55 else "2026-12-06" if int(no[3:]) >= 33 else "2026-12-05"} 대화로 결정'
        body = (f'<h1>시스템 결정 {no}. {il(ti)}</h1><div class="meta">{meta}</div>'
                '<div class="box">질문과 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. '
                '굵은 기호가 추천안, 파란 행이 고른 안이다. 같은 그룹의 앞부분 원문은 그룹 첫 결정의 경위 칸에 있다.</div>' + one(c))
        n = fname(no, ti)
        doc = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>시스템 결정 {no}. {il(ti)}</title>'
               f'<style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:14px}}</style></head><body>{body}</body></html>')
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(doc)
        names.append(n)
    assert len(set(names)) == len(names)
    open(os.path.join(out, 'names.txt'), 'w', encoding='utf-8').write('\n'.join(names) + '\n')
    print(len(names))


if __name__ == '__main__':
    main(sys.argv[1])
