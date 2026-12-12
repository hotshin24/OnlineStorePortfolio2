# 창고 법률 검토 결정 기록 (2026-12-12, WC-195~WC-200, choineiu24 계정, 이어서 2026-12-13 WC-266, reviewelio24 계정, 원문 orig/23_법적절차반출.md). 질문 원문은 orig/22_법률검토.md(대화에서 낸 메시지 그대로). wms/col_review.py가 build()를 불러 C 끝에 더한다.
import re, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'handoff'))
from q1210 import _split
SRC = open(os.path.join(HERE, 'orig', '22_법률검토.md'), encoding='utf-8').read().replace('**추천: ', '**추천 ')
ANS = {1: 'a, a, a', 2: 'b, a, a'}
GROUP = {195: 1, 196: 1, 197: 1, 198: 2, 199: 2, 200: 2}
SEL = {198: 'B'}
T = {
195: '`SCM_FREEBIE_ITEM`',
196: '`SCM_FREEBIE_ITEM` `KC_CERTIFICATION_NO`',
197: '`SCM_RECEIPT_LINE` 고객 물품 그룹, `SCM_DISPOSAL_WORK_LINE` `RECEIPT_LINE_ID`',
198: '`SCM_RECEIPT_LINE` `RELEASED_AT`',
199: '`WAREHOUSE_POLICY` `UNIDENTIFIED_RECHECK_DAYS`·`UNIDENTIFIED_LONG_KEEP_DAYS`',
200: '`SCM_DISPOSAL_WORK` 세금계산서 그룹',
}
REF = {
195: '고시 칸 없음. `CONFIRM` "사은품 상품정보 고시"와 정책명세 미결 문장을 닫음. 정책명세 사은품 고객 표시 조 항을 근거(고시 Ⅱ-1, 부당한 표시·광고 고시 16, 프로모션 PM-43 A)로 고침. `DISPLAY_DESC` 설명의 [확인 필요]를 지움.',
196: '사은품 품목 `KC_CERTIFICATION_NO` `VARCHAR(30)` NULL(그룹 "안전 인증", 고객 표시 다음). 대상 품목이면 사용 여부를 Y로 바꿀 때 필수인지 앱 검사. 증정이 법령상 "유통"에 들어가는지 [확인 필요: 법무]를 `CONFIRM` 새 항목 "사은품 KC 인증 의무"와 정책명세 미결로. 컬럼 +1.',
197: '주인을 못 찾은 고객 물품은 처분하지 않고 계속 보관(민법 734·737조, 상법 62조, 유실물 아님·취득시효 불가). 처분 작업 줄 `RECEIPT_LINE_ID`는 처리 구분이 미입고 반송인 입고 줄만(미확인·고객 물품 줄 불가, 앱 검사 + 매일 검증). 시스템 밖 법적 절차(민법 490조)를 밟았으면 결과를 `GOODS_DESC`에 적고 반출([변경] 2026-12-13 WC-266 A로 결과 칸 `LEGAL_DISPOSAL_RESULT_DESC`를 따로 둠). `CONFIRM` "주인을 못 찾은 고객 물품"과 정책명세 미결 문장을 닫음. 정책명세 새 조 "고객 물품 보관 (2차)".',
198: '칸 없음. `RELEASED_AT` 설명: 회사 재고로 옮기는 것은 클레임 상품의 미확인 입고 번호로 연결되고 반품 검수가 끝난 경우만(앱 검사 + 매일 검증, 클레임 CL-100·CL-101), 그 밖의 반출은 고객 반송(반출 운송장)뿐. [보완] 2026-12-13 WC-266 A로 법적 절차(매각·공탁)도 반출로 인정.',
199: '정책값 2개 [예]: `UNIDENTIFIED_RECHECK_DAYS` 30일(고객센터 재대조 알림), `UNIDENTIFIED_LONG_KEEP_DAYS` 365일(법무 검토 알림), 값 번호는 창고 늦은 블록 3 정책 값 끝(104500·104501). 알림 종류 2개는 알림 넘김.',
200: '일괄 매각은 과세 공급(부가가치세법 9조, 공급시기 15조 1항 1호 인도일, 세금계산서 32조, 소매업 면제 시행령 71조 1항 2호는 받는 쪽이 요구하지 않을 때만). 처분 작업에 새 그룹 "세금계산서" 4칸: `SALE_SUPPLY_AMT`, `SALE_VAT_AMT`, `TAX_INVOICE_APPROVAL_NO`(값이 있으면 UK), `TAX_INVOICE_ISSUED_DT`. CHECK: 매각이 아니면 4칸 NULL, 완료된 매각이면 공급가액 + 부가세 = `SALE_AMT`, 세금계산서 두 칸 함께 NULL/NOT NULL. 매출 계정과 월 부가세 반영은 정산 넘김 [확인 필요: 회계]. `CONFIRM` "일괄 매각의 매출·부가가치세"를 회계 계정만 남기게 고침. 컬럼 +4.',
}
def build():
    sec = {int(m.group(1)): (m.group(2).strip(), m.group(3).strip()) for m in re.finditer(r'^### WC-(\d+)\. ([^\n]+)\n(.*?)(?=^### |^---|^## |\Z)', SRC, re.S | re.M)}
    assert sorted(sec) == list(range(195, 201)), sorted(sec)
    head = SRC[:SRC.index('## 질문 (대화 원문)')].replace('# 창고 법률 검토 질문 (2026-12-12, choineiu24 계정)', '').strip()
    q = SRC[SRC.index('## 질문 (대화 원문)') + len('## 질문 (대화 원문)'):]
    intro = q[:q.index('## 그룹 1')].strip().replace('**', '')
    out = []
    for n in range(195, 201):
        ti, body = sec[n]; g = GROUP[n]
        w, opts, rec, rs = _split(body)
        assert len(opts) == 3 and rec, n
        sel = SEL.get(n, 'A'); assert sel == rec, n
        if n == 195: pre = head + '\n\n[대조 결과·질문 목록 원문]\n' + intro + '\n\n[질문 원문]\n'
        elif n == 198: pre = '경위·대조 결과·질문 목록은 WC-195 경위.\n\n[질문 원문 (그룹 2)]\n'
        else: pre = '경위·대조 결과·질문 목록은 WC-195 경위.\n\n[질문 원문]\n'
        out.append(('WC-%d' % n, ti, T[n], pre + w, opts, rec, rs, sel, f'"{ANS[g]}" (그룹 {g}), 추천안', REF[n]))
    t = open(os.path.join(HERE, 'orig', '23_법적절차반출.md'), encoding='utf-8').read().replace('**추천: ', '**추천 ')
    h, body = t.split('## 질문 (대화 원문)')
    ti, body = re.search(r'### WC-266\. ([^\n]+)\n(.*)', body, re.S).groups()
    w, opts, rec, rs = _split(body)
    assert len(opts) == 3 and rec == 'A'
    out.append(('WC-266', ti, '`SCM_RECEIPT_LINE` `LEGAL_DISPOSAL_RESULT_DESC`·`RELEASED_AT`', h.split('\n', 1)[1].strip() + '\n\n[질문 원문]\n' + w, opts, rec, rs, 'A', '"a", 추천안',
        '입고 줄 고객 물품 그룹에 `LEGAL_DISPOSAL_RESULT_DESC` `VARCHAR(167)` NULL. 법적 절차도 반출로 인정하고, 정리 배치는 이 칸을 지우지 않음(행 보관 기간까지). '
        '반영 때 더한 CHECK: 값이 있으면 처리 구분이 미확인·고객 물품이고 반출 일시가 있고 반출 운송장은 NULL. `GOODS_DESC` 설명의 결과 문장을 옮기고 정책명세 고객 물품 조 2·3항을 고침. 컬럼 +1. 1차 DDL 영향 없음(2차 테이블).'))
    return out
