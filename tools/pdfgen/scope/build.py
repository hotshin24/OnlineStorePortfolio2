# 차수(1차 범위) 결정 기록: 결정 하나당 HTML 하나 → Chrome PDF → docs/pdf/결정/차수결정/
# 원문은 decision.txt (inv/add_decision.py와 같은 형식: @@번호, #title, #target, #what, #ex, #opt X 세 줄, #rec, #reason, #choice, #answer, #apply).
# 화면 모양은 재고 결정 PDF와 같다 (inv/decision.py의 one, CSS를 빌려 쓴다).
# 사용: python3 tools/pdfgen/scope/build.py <출력폴더>
import os, re, sys
H = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(H, '..', 'inv'))
from decision import CSS, EXTRA_CSS, il, one

DAY = '2026-11-28'
DAYS = {'1차-9': '2026-11-30', **{f'차수-{n}': '2026-12-13' for n in range(1, 13)}, **{f'차수-{n}': '2026-12-15' for n in range(13, 17)}, '차수-17': '2026-12-19', '차수-18': '2026-12-19', '차수-19': '2026-12-19', '차수-20': '2026-12-20'}  # 다른 날 결정한 것 (차수-1~차수-11은 2·3·4차 나누기, 차수-12는 이어받은 의존 검사, 차수-13~차수-15는 4단계 때 4차 창고 작업에 기대는 곳, 차수-16은 5단계 때 4차 정산에 기대는 곳)
# 나중에 바뀐 결정: 첫 쪽에 빨간 변경 안내 상자
CHANGED = {
 '1차-1': '2026-12-13과 12-20에 일부 바뀌었다. 결제한 뒤 창고가 일을 시작하기 전이면 고객이 주문 전체를 취소할 수 있고(주문 OC-370 A), 배송 완료 뒤의 반품도 1차에 받는다(주문 OC-371 A, 차수-20 A로 고객 반품 신청까지). 교환과 수선은 2차 그대로다.',
 '차수-10': '2026-12-20 회원 C-311로 회원 배송지 주소록(`MBR_DELIVERY_ADDRESS`)을 2차에서 1차로 당겼다. 나머지 테이블의 차수는 그대로다.',
 '차수-17': '2026-12-19 차수-18로 바뀌었다. 당긴 테이블 3개는 1차에 만들어 두기만 하고 쓰는 것은 2차부터다(결제 PYC-228 A로 1차 결제가 카드·간편결제만이 됨).',
 '차수-2': '2026-12-20 차수-20으로 클레임 테이블 4개를 1차로 당겼다(고객 반품 신청, 클레임 CL-107 A). 교환·수선 등 나머지 클레임 기능은 2차 그대로다.',
 '1차-3': '2026-11-30 1차-9 B로 바뀌었다. 회원 배송지(`MBR_DELIVERY_ADDRESS`)는 2차다. 1차에는 주문마다 주소를 입력하고 주문 스냅샷에만 남기며, 회원 `DEFAULT_DELIVERY_ADDRESS_ID`는 "1차 생성 (2차 사용, FK 2차)"이다.',
 '1차-2': '2026-12-02 재고 IC-363 재확인 A로 바뀌었다. 1차는 창고 2곳(출고 센터, 보관 센터)과 기초 재고로 시작하고, 창고 간 이동을 입고 예정(유형 창고 이동, IC-358 C)으로 만들기 위해 입고 예정을 1차로 옮겼다. 1차 입고 예정은 창고 이동 유형만 쓰고 생산 입고는 2차 그대로다.',
 '1차-5': '2026-11-30 1차-9 B로 바뀌었다. 이때 더한 6개 중 가입 유입 경로, PG 코드 대응, 안전 재고 변경 이력, 월 마감, 운임표 5개는 2차로 옮겼다(카드사 가맹점 계약만 1차에 남음). DB 제약으로 막히지 않음을 다시 확인했다: 운임 4개는 모두 NULL이면 통과, 결제는 PG 원래 값으로 CHECK 통과, 나머지는 애플리케이션 규칙이다. 1차 테이블은 38개다.',
 '1차-6': '2026-12-13 차수-8 A로 2·3·4차에 넓혔다: 컬럼 차수는 테이블 차수, FK 제약 차수는 자식·부모 중 늦은 차수, "n차 생성 (m차 사용)"의 m과 값 단위 차수는 그 기능의 차수다. 아래 본문의 "2차"는 당시 기록이다.',
 '1차-9': '2026-12-02 재고 IC-363 재확인 A로 바뀌었다. 재고 1차 테이블에 입고 예정, 재고 예외, 재고 대사 실행을 더하고(창고 이동, 내부 대사 ⑥, 이동 중 분실), 창고·로케이션 WMS 최소 설계 2개(IC-352 B, IC-354 A)를 1차로 만든다. 재고 1차는 5개에서 8개 + WMS 2개, 1차 테이블 전체는 45개에서 50개다. 1차에는 WMS가 없어 INV·WMS 대사는 돌리지 않는다. 안전 재고 변경 이력·월 마감은 2차 그대로다. 2026-12-13 주문 OC-366 A로 "1차는 상품 상세의 바로 구매만"이 "바로 구매와 브라우저 장바구니"로 바뀌었다. 장바구니 테이블 `ORD_CART`는 2차 그대로이고, 고객 앱이 브라우저 저장소에 담아 주문 생성 요청(진입 경로 `CART`)으로 보낸다. 2026-12-20 회원 C-311로 회원 배송지 주소록도 1차로 당겼다.',
}


def load():
    recs = []
    for blk in open(os.path.join(H, 'decision.txt'), encoding='utf-8').read().split('@@')[1:]:
        lines = blk.split('\n'); no = lines[0].strip(); f = {}; opts = []; key = None; buf = []
        def flush():
            if key is None: return
            txt = '\n'.join(buf).strip('\n')
            if key.startswith('opt'):
                m, p, c = txt.split('\n'); opts.append((key[4:], m, p, c))
            else: f[key] = txt
        for ln in lines[1:]:
            if ln.startswith('#'):
                flush(); k, _, v = ln[1:].partition(' ')
                if k == 'opt': key = 'opt ' + v; buf = []
                else: key = k; buf = [v] if v else []
            else: buf.append(ln)
        flush()
        recs.append((no, f['title'], f['target'], f['what'], f['ex'], opts, f['rec'], f['reason'].replace('\n', ' '),
                     f['choice'], f['answer'], f['apply'].replace('\n', ' ')))
    return recs


def main(out):
    os.makedirs(out, exist_ok=True)
    for c in load():
        no, ti, tg = c[0], c[1], c[2]
        day = DAYS.get(no, DAY)
        db = 'MySQL 8.4 LTS' if no.startswith('차수') else 'Oracle 21c XE'
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · {db} · 차수 결정 · {tg.replace("`", "")} · {day} 대화로 결정'
        body = (f'<h1>차수 결정 {no}. {il(ti)}</h1><div class="meta">{meta}</div>'
                '<div class="box">질문, 설명·예시, 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. '
                '굵은 기호가 추천안, 파란 행이 고른 안이다. ' + (f'{day} 2·3·4차 나누기 질문 원문을 옮겨 적었다.' if no.startswith('차수') else '2026-11-28 사용자 요청으로 대화 원문을 옮겨 적었다.') + '</div>'
                + (f'<div class="box" style="border:2px solid #c00;color:#900"><b>변경 안내</b><br>{il(CHANGED[no])}</div>' if no in CHANGED else '') + one(c))
        n = f"차수결정_{no}_{re.sub(r'[^0-9A-Za-z가-힣]', '', ti).replace('23차', '2-3차')}"  # 2·3차의 가운뎃점이 빠져 23차로 읽히지 않게
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(
            f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>차수 결정 {no}. {il(ti)}</title>'
            f'<style>{CSS}{EXTRA_CSS}</style></head><body>{body}</body></html>')
        print(n)


if __name__ == '__main__':
    main(sys.argv[1])
