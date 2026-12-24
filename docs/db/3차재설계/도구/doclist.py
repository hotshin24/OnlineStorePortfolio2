"""3차 테이블 이름이 든 PDF의 목록을 만든다. python3 doclist.py <hit.json> (저장소 루트에서)
hit.json은 docs/pdf의 모든 PDF 글자에서 3차 테이블 44개 이름을 센 것(저장소 밖 도구 s9/tool/pdfall.swift, pdfmatch.py). 담당과 원본은 문서관리 대장을 따른다."""
import csv, json, os, re, sys, unicodedata
H = os.path.dirname(os.path.abspath(__file__)); nf = lambda s: unicodedata.normalize('NFC', s)
Q = {'MBR_TAG': 'C-401', 'MBR_MEMBER_TAG': 'C-401', 'MBR_WISHLIST_ITEM': '', 'MBR_RESTOCK_NOTIFICATION_REQUEST': 'C-402', 'MBR_LAUNCH_NOTIFICATION_REQUEST': 'C-402',
 'MBR_RECENTLY_VIEWED_ITEM': 'C-403', 'MBR_PREFERENCE': 'C-404', 'MBR_ADVERTISING_PLATFORM_SHARE_HIST': 'C-405', 'PRD_FABRIC': 'PC-401', 'PRD_STYLE_FABRIC': 'PC-401', 'PRD_STYLE_MEDIA_USAGE': '',
 'PRD_STYLE_FUNCTIONAL_CLAIM': 'PC-402', 'PRD_STYLE_RELATION': 'PC-403', 'PRD_SEARCH_INDEX_OUTBOX': 'PC-404', 'SYS_SEARCH_KEYWORD_LOG': 'SY-102', 'SYS_APP_VERSION': 'SY-101', 'SYS_IP_ACCESS_EXCEPTION': 'SY-103',
 'PRM_DISPLAY_RULE': 'PM-401', 'PRM_DISPLAY_EXCEPTION': 'PM-401', 'PRM_DISPLAY_MAPPING': 'PM-402', 'PRM_DISPLAY_TARGET': 'PM-403', 'PRM_DISPLAY_CONTENT_PRODUCT': 'PM-404', 'PRM_DISPLAY_PUBLISH_HIST': 'PM-405',
 'PRM_EXHIBITION': 'PM-406', 'PRM_DISPLAY_CONTENT': 'PM-406', 'PRM_NOTICE': 'PM-406', 'PRM_REVIEW': 'PM-407 PM-408 PM-410', 'PRM_REVIEW_HELPFUL': 'PM-409',
 'CLM_INQUIRY': 'CL-201 CL-202 CL-203 CL-208', 'CLM_ANSWER_TEMPLATE': 'CL-204'}
def main():
    hit = {nf(p): h for p, h in json.load(open(sys.argv[1])).items()}
    led = {nf(r[0])[9:]: r for r in csv.reader(open('docs/문서관리/PDF_관리대장.tsv', encoding='utf-8'), delimiter='\t')}
    out = [['PDF (docs/pdf 아래)', '갈래', '원본 문서', '담당 (대장)', '3차 테이블 수', '3차 테이블', '먼저 답할 질문']]
    for p in sorted(hit):
        r = led.get(p, [''] * 9); T = sorted(hit[p]); q = sorted({x for t in T for x in Q.get(t, '').split()})
        out.append([p, r[2] or '대장에 없음', r[1], r[6], str(len(T)), ', '.join(T), ', '.join(q)])
    with open(os.path.join(H, '../문서반영목록_3차.tsv'), 'w', encoding='utf-8') as f: f.write('\n'.join('\t'.join(r) for r in out) + '\n')
    import collections; print(len(out) - 1, collections.Counter(r[1] for r in out[1:])); print(collections.Counter(r[3] for r in out[1:] if r[1] == '현재'))
    print([r[0] for r in out[1:] if r[1] == '대장에 없음'])
main()
