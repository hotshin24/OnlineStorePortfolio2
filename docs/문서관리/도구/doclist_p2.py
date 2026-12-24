"""승인된 2차 테이블 27개의 이름이 든 PDF 목록 (24번 세션).
python3 docs/문서관리/도구/doclist_p2.py <all.txt>   (저장소 루트에서, PDF를 읽지 않음)
all.txt는 9번이 2026-12-24 밤에 docs/pdf의 PDF에서 뽑아 둔 글자(저장소 밖 s9/pdfscan). 형식: \\x01경로\\x02쪽수\\x02글자.
새로 만들 5개(할인 규칙 등)는 그때 PDF에 없던 이름이라 나오지 않는다. 담당과 원본은 관리대장을 따른다."""
import collections, csv, re, sys, unicodedata
nf = lambda s: unicodedata.normalize('NFC', s)
G = {'배송 13': '''DLV_WAYBILL_ACCIDENT DLV_PICKUP_WAYBILL_ACCIDENT DLV_PICKUP_REQUEST_ITEM DLV_PICKUP_WAYBILL_ITEM DLV_COURIER_RATE DLV_REMOTE_AREA_POSTCODE
  DLV_PICKUP_REQUEST DLV_PICKUP DLV_PICKUP_WAYBILL DLV_PICKUP_STATUS_HIST DLV_TRACKING_EVENT DLV_PICKUP_TRACKING_EVENT DLV_COURIER_INTERFACE_LOG''',
     '마케팅·전시 12': '''PRM_CAMPAIGN PRM_DISCOUNT_POLICY PRM_DISCOUNT_POLICY_RULE PRM_DISCOUNT_POLICY_BUDGET_LEDGER PRM_DISCOUNT_POLICY_DAILY_STAT PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE
  PRM_DISCOUNT_POLICY_APPROVAL_HIST PRM_DISCOUNT_POLICY_TARGET PRM_MEMBER_COUPON PRM_MEMBER_COUPON_HIST PRM_COUPON_PACK PRM_COUPON_PACK_ITEM''',
     '회원 2': 'MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT MBR_SANCTION'}
OF = {t: g for g, v in G.items() for t in v.split()}
assert len(OF) == 27
RX = re.compile('(' + '|'.join(sorted(OF, key=len, reverse=True)) + ')(?![A-Z_])')


def main():
    led = {nf(r[0]): r for r in csv.reader(open('docs/문서관리/PDF_관리대장.tsv', encoding='utf-8'), delimiter='\t')}
    out, n = [], 0
    for b in open(sys.argv[1], encoding='utf-8').read().split('\x01')[1:]:
        p, _, t = b.split('\x02', 2); n += 1
        c = collections.Counter(RX.findall(re.sub(r'\s+', '', t)))
        if not c: continue
        p = nf(p); r = led.get('docs/pdf/' + p.split('docs/pdf/')[-1])
        if r and r[2] == '제외': continue
        out.append([p, r[2] if r else '대장에 없음', r[1] if r else '', r[6] if r else '', ', '.join(sorted({OF[x] for x in c})), str(len(c)), ', '.join(sorted(c))])
    out.sort(key=lambda r: (r[1] != '현재', r[0]))
    with open('docs/문서관리/문서반영목록_2차확정27.tsv', 'w', encoding='utf-8') as f:
        f.write('\n'.join('\t'.join(r) for r in [['PDF (docs/pdf 아래)', '갈래', '원본 문서', '담당 (대장)', '묶음', '테이블 수', '테이블']] + out) + '\n')
    print('본 PDF', n, '나온 PDF', len(out), collections.Counter(r[1] for r in out))
    for g in G: print(g, collections.Counter(r[1] for r in out if g in r[4]))
    print(sorted(set(OF) - {x for r in out for x in r[6].split(', ')}))
    for r in out:
        if r[1] != '기록': print(r[0], '|', r[3], '|', r[4], '|', r[5])


main()
