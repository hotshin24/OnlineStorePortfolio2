# 통계 결정 기록을 결정 하나당 HTML 하나로 만든다 (sys/split.py와 같은 방식, 2026-12-10).
# 데이터와 본문은 col_review.py의 C와 one()에 있다. 전체 기록은 운영 기반 묶음 결정 기록의 통계 부.
# 사용: python3 split.py <출력폴더>  → <출력폴더>/통계결정_ST-NN_<제목>.html (결정 수만큼)과 목록 names.txt
#       각 HTML을 Chrome headless로 PDF → docs/pdf/결정/운영기반결정/
import os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from col_review import C, CSS, il, one, _first


def fname(no, title):
    return f"통계결정_ST-{int(no[3:]):02d}_{re.sub(r'[^0-9A-Za-z가-힣]', '', title)}"


def main(out):
    os.makedirs(out, exist_ok=True)
    names = []
    for c in C:
        no, ti = c[0], c[1]
        grp = c[8].split(' 답 ')[0]
        if no == 'ST-39':  # 2026-12-12 생산·소싱 넘김 받기 (경위·질문 목록은 재고 IC-530 경위)
            grp, g0 = '생산·소싱 넘김 받기 그룹 3', '재고 IC-530'
        elif no == 'ST-40':  # 2026-12-13 창고 본 설계 넘김 받기 나머지 몫 (경위·질문 목록은 재고 IC-533 경위)
            grp, g0 = '창고 본 설계 넘김 받기 그룹 3', '재고 IC-533'
        elif no == 'ST-41':  # 2026-12-19 1차 물리명 8건 맞추기 (경위는 상품 PC-362 경위)
            grp = '1차 물리명 맞추기'; g0 = '상품 PC-362'
        else:
            g0 = next(f for g, f in _first.items() if grp == (f'그룹 {g}' if g < 9 else '법률 검토 (ST-36~ST-38)'))
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · 운영 기반 묶음 통계 결정 · {grp} · {"2026-12-19" if no == "ST-41" else "2026-12-13" if no == "ST-40" else "2026-12-12" if no == "ST-39" else "2026-12-10"} 대화로 결정'
        body = (f'<h1>통계 결정 {no}. {il(ti)}</h1><div class="meta">{meta}</div>'
                '<div class="box">질문과 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. '
                f'굵은 기호가 추천안, 파란 행이 고른 안이다. 패턴 검토 원문은 ST-1 경위 칸, 이 그룹 질문 메시지의 앞부분은 {g0} 경위 칸(같은 폴더의 PDF)에 있다.</div>' + one(c))
        n = fname(no, ti)
        doc = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>통계 결정 {no}. {il(ti)}</title>'
               f'<style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:14px}}</style></head><body>{body}</body></html>')
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(doc)
        names.append(n)
    assert len(set(names)) == len(names)
    open(os.path.join(out, 'names.txt'), 'w', encoding='utf-8').write('\n'.join(names) + '\n')
    print(len(names))


if __name__ == '__main__':
    main(sys.argv[1])
