# 결정 기록을 결정 하나당 HTML 하나로 만든다 (sys/split.py와 같은 방식, 2026-12-06 사용자 "결정 pdf 진행").
# 대상: 관리자(AD), 배치(BT), 알림(NT), 공통코드(CM), WMS(WC), 클레임(CL, 2026-12-06), 프로모션(PM, 2026-12-06), 전시(PM-50~, 2026-12-07), 리뷰(PM-101~, 2026-12-08). 데이터는 각 도메인 col_review.py의 C(와 CHANGED)를 읽고,
# 본문 모양은 각 col_review.py의 전체 기록과 같다(그 파일들은 그리는 코드를 __main__ 안에 두어 여기서 다시 쓴다).
# 사용: python3 split_decisions.py <도메인 adm|bat|ntf|common|wms|clm|prm|dsp|rvw|cs|stl|sou> <출력폴더>
#       → <출력폴더>/<접두어>결정_<번호>_<제목>.html과 목록 names.txt. 각 HTML을 Chrome headless로 PDF → docs/pdf/결정/<접두어>결정/
import os, re, sys, html, importlib.util

HERE = os.path.dirname(os.path.abspath(__file__))
DOM = {  # 도메인: (폴더 이름 접두어, 문서 이름, 번호 접두어, 12-06 결정 번호)
    'adm': ('관리자', '관리자 도메인', 'AD', {'AD-23'} | {f'AD-{n}' for n in range(24, 30)}),
    'bat': ('배치', '배치 도메인', 'BT', {f'BT-{n}' for n in range(25, 44)}),
    'ntf': ('알림', '알림 도메인', 'NT', {f'NT-{n}' for n in range(29, 44)}),
    'common': ('공통코드', '공통코드 (CMM)', 'CM', set()),
    'wms': ('창고', '창고 도메인', 'WC', set()),
    'clm': ('클레임', '클레임 도메인', 'CL', {f'CL-{n}' for n in range(1, 43)}),  # 모두 12-06
    'prm': ('프로모션', '프로모션 도메인', 'PM', {f'PM-{n}' for n in range(1, 50)}),  # 모두 12-06 (clm과 같은 구조)
    'dsp': ('전시', '전시 도메인', 'PM', set()),  # 모두 12-07 (DAY7, prm과 같은 구조, PM-50~)
    'rvw': ('리뷰', '리뷰 도메인', 'PM', set()),  # 모두 12-08 (DAY8, dsp와 같은 구조, PM-101~)
    'stl': ('정산', '정산', 'WC', set()),  # 12-11~12 (DAY는 stl/col_review.py의 그룹별 날짜, cs와 같은 구조, WC-14~WC-58)
    'cs': ('고객센터', '고객센터 도메인', 'CL', set()),
    'sou': ('생산소싱', '생산·소싱', 'WC', set()),  # 모두 12-12 (DAY는 sou/col_review.py, stl과 같은 구조, WC-201~WC-265, WC-268은 12-13)  # 모두 12-08 (DAY8, clm과 같은 구조, CL-43~)
}
# 12-06 결정 묶음의 질문 목록이 있는 결정 (알림 법률 검토 NT-29, 별표 6 대조 NT-37, 관리자 법률 검토 AD-24, 배치 법률 검토 BT-25, 배치 넘김 작업 BT-32)
LATE_FIRST = {**{f'NT-{n}': 'NT-29' for n in range(29, 37)}, 'NT-37': 'NT-37', **{f'AD-{n}': 'AD-24' for n in range(24, 30)}, **{f'BT-{n}': 'BT-25' for n in range(25, 30)}, 'BT-30': 'BT-30', 'BT-31': 'BT-30', **{f'BT-{n}': 'BT-32' for n in range(32, 37)}, **{f'BT-{n}': 'BT-37' for n in range(37, 42)}, **{f'NT-{n}': 'NT-38' for n in range(38, 41)}, **{f'BT-{n}': 'BT-42' for n in range(42, 44)}, **{f'NT-{n}': 'NT-41' for n in range(41, 44)}}  # BT-37~·NT-38~ 클레임 넘김 (NT-38 경위가 배치 BT-37을 가리킴), BT-42~·NT-41~ 프로모션 넘김 2 (NT-41 경위가 배치 BT-42를 가리킴)
DAY10 = {f'BT-{n}' for n in range(46, 49)} | {f'NT-{n}' for n in range(44, 49)} | {'AD-30', 'AD-31', 'CM-38'}  # 2026-12-10 운영 기반 넘김 받기 (질문 원문 handoff/orig_2026-12-10.md)
LATE_FIRST.update({**{f'BT-{n}': 'BT-46' for n in range(46, 49)}, **{f'NT-{n}': 'NT-44' for n in range(44, 49)}, 'AD-30': 'AD-30', 'AD-31': 'AD-30', 'CM-38': 'CM-38'})
DAY10 |= {f'PM-{n}' for n in range(148, 151)} | {f'CL-{n}' for n in range(92, 95)}  # 2026-12-10 넘김 받기 2-3 (질문 원문 handoff/orig_2026-12-10d.md, 질문 목록은 PM-148 경위)
LATE_FIRST.update({**{f'PM-{n}': 'PM-148' for n in range(148, 151)}, **{f'CL-{n}': 'CL-92' for n in range(92, 95)}})
DAY10 |= {'CL-95'}; LATE_FIRST['CL-95'] = 'CL-95'  # 2026-12-10 통계 넘김 받기 (질문 원문 handoff/orig_2026-12-10e.md, 상품 PC-334~PC-338과 같은 질문)
DAY12 = {f'WC-{n}' for n in range(101, 129)}  # 2026-12-12 사은품·운영자재 품목 마스터 (질문 원문 wms/orig/*.md, 패턴 검토·질문 목록은 WC-101 경위)
LATE_FIRST.update({f'WC-{n}': 'WC-101' for n in range(101, 129)})
DAY12 |= {f'WC-{n}' for n in range(129, 195)}; LATE_FIRST.update({f'WC-{n}': 'WC-129' for n in range(129, 195)})  # 2026-12-12 창고 본 설계 (wms/orig/10~21, 패턴 검토·반영 범위는 WC-129 경위)
DAY13 = {'WC-266'}; LATE_FIRST['WC-266'] = 'WC-266'  # 2026-12-13 법적 절차 반출 (wms/orig/23_법적절차반출.md)
DAY12 |= {f'WC-{n}' for n in range(195, 201)}; LATE_FIRST.update({f'WC-{n}': 'WC-195' for n in range(195, 201)})  # 2026-12-12 창고 법률 검토 (wms/orig/22_법률검토.md, 대조 결과·질문 목록은 WC-195 경위)
DAY12 |= {'PM-151', 'PM-152'}; LATE_FIRST.update({'PM-151': 'IC-525', 'PM-152': 'IC-525'})
DAY12 |= {'AD-32', 'AD-33', 'BT-49', 'BT-50'}; LATE_FIRST.update({k: 'WC-59' for k in ('AD-32', 'AD-33', 'BT-49', 'BT-50')})  # 2026-12-12 정산 넘김 받기 (handoff/orig_2026-12-12b.md, 경위·질문 목록은 정산 WC-59 경위)  # 2026-12-12 사은품·운영자재 넘김 받기 (handoff/orig_2026-12-12.md, 경위·질문 목록은 재고 IC-525 경위)
_A12 = {'CL-96', 'CL-97', 'CL-98', 'CM-39', 'BT-51', 'NT-49'}; DAY12 |= _A12; LATE_FIRST.update({k: 'CL-96' for k in _A12})  # 2026-12-12 배송 사고 넘김 받기 (handoff/orig_2026-12-12c.md, 경위·질문 목록은 고객센터 CL-96 경위, 정산 WC-64~WC-66은 stl/col_review.py 그룹 11)
_E12 = {'CL-99', 'CL-100', 'CL-101'}; DAY12 |= _E12; LATE_FIRST.update({k: 'DC-223' for k in _E12})  # 2026-12-12 창고 본 설계 넘김 받기 클레임 몫 (handoff/orig_2026-12-12e.md, 경위·질문 목록은 배송 DC-223 경위)
_A12d = {'AD-34', 'BT-52', 'NT-50'} | {f'WC-{n}' for n in range(67, 73)}; DAY12 |= _A12d; LATE_FIRST.update({k: 'IC-530' for k in _A12d})  # 2026-12-12 생산·소싱 넘김 받기 (handoff/orig_2026-12-12d.md, 경위·질문 목록은 재고 IC-530 경위)
_A13 = {'WC-267', 'AD-35', 'BT-53', 'NT-51'}; DAY13 |= _A13; LATE_FIRST.update({k: 'IC-533' for k in _A13})  # 2026-12-13 창고 본 설계 넘김 받기 나머지 몫 (handoff/orig_2026-12-13.md, 경위·질문 목록은 재고 IC-533 경위)
_B13 = {'NT-52', 'NT-53', 'BT-54', 'CL-102'}; DAY13 |= _B13; LATE_FIRST.update({k: 'NT-52' for k in _B13})  # 2026-12-13 창고 법률 검토 넘김 받기 알림·클레임 몫 (handoff/orig_2026-12-13b.md, 경위·질문 목록은 알림 NT-52 경위)
_C13 = {f'AD-{n}' for n in range(36, 46)}; DAY13 |= _C13; LATE_FIRST.update({k: 'AD-36' for k in _C13})  # 2026-12-13 1차 관리자 메뉴와 역할별 권한 (handoff/orig_2026-12-13c.md, 경위·질문 목록은 AD-36 경위)
DAY13 |= {'CM-40'}; LATE_FIRST['CM-40'] = '시스템 SY-69'  # 2026-12-13 1차 설계에 남은 빈 곳 메우기 (handoff/orig_2026-12-13-p1gap.md, 경위·질문 목록은 시스템 SY-69 경위)
_P13 = {f'CM-{n}' for n in range(41, 52)}; DAY13 |= _P13; LATE_FIRST.update({k: 'CM-41' for k in _P13})  # 2026-12-13 1차 정책값 [미정] 정하기 (handoff/orig_2026-12-13-policy.md, 경위·질문 목록은 공통코드 CM-41 경위)
_Q13 = {'BT-55', 'NT-55'}; DAY13 |= _Q13; LATE_FIRST.update({k: '재고 IC-539' for k in _Q13})  # 2026-12-13 [일부 반영] 넘김 줄 중 1차 남은 일 (handoff/orig_2026-12-13-p1rest.md, 경위·질문 목록은 재고 IC-539 경위)
_C13 = {'BT-56', 'NT-56'}; DAY13 |= _C13; LATE_FIRST.update({k: '회원 C-292' for k in _C13})  # 2026-12-13 확인 목록 1차 남은 항목 (handoff/orig_2026-12-13-confirm.md, 경위·질문 목록은 회원 C-292 경위)
DAY13 |= {'NT-54'}; LATE_FIRST['NT-54'] = '상품 PC-347'  # 2026-12-13 넘김 남은 일 정리 (handoff/orig_2026-12-13-rest.md, 경위·질문 목록은 상품 PC-347 경위)
_L13 = {'CM-52', 'CM-53'}; DAY13 |= _L13; LATE_FIRST.update({k: 'CM-52' for k in _L13})  # 2026-12-13 공통코드 법률 검토 (handoff/orig_2026-12-13-cmlaw.md, 경위·질문 목록은 CM-52 경위)
_M13 = {'CM-54', 'CM-55'}; DAY13 |= _M13; LATE_FIRST.update({k: 'CM-54' for k in _M13})  # 2026-12-13 결제 정책값 [예] 확정 (handoff/orig_2026-12-13-cmpay.md, 경위·질문 목록은 CM-54 경위)
DAY13 |= {'AD-46'}; LATE_FIRST['AD-46'] = '재고 IC-540'  # 2026-12-13 구현이 앞서 간 설계 반영 (handoff/orig_2026-12-13-drift.md, 경위·질문 목록은 재고 IC-540 경위)
DAY13 |= {'NT-57'}; LATE_FIRST['NT-57'] = 'NT-57'  # 2026-12-13 비밀번호 재설정 링크 메일 알림 종류 (handoff/orig_2026-12-13-login2.md)
_D13 = {'AD-47', 'AD-48', 'AD-49'}; DAY13 |= _D13; LATE_FIRST.update({k: 'AD-47' for k in _D13})  # 2026-12-13 관리자 1차 화면 ① 전 빈 곳 (handoff/orig_2026-12-13-adm.md, 경위·질문 목록은 AD-47 경위)
_O13 = {'NT-58', 'NT-59', 'BT-57'}; DAY13 |= _O13; LATE_FIRST.update({k: 'NT-58' for k in _O13})  # 2026-12-13 관리자 1차 화면 ③ 재고·운영 전 빈 곳 (handoff/orig_2026-12-13-ops.md, 경위·질문 목록은 알림 NT-58 경위)
_Q13 = {'AD-50', 'AD-51'}; DAY13 |= _Q13; LATE_FIRST.update({k: 'AD-50' for k in _Q13})  # 2026-12-13 관리자 주문 화면 전 빈 곳 (handoff/orig_2026-12-13-ordperm.md)
_W13 = {'NT-60', 'NT-61'}; DAY13 |= _W13; LATE_FIRST.update({k: 'NT-60' for k in _W13})  # 2026-12-13 1차 청약철회 환불 마무리 (handoff/orig_2026-12-13-wref.md, 질문 목록은 결제 PYC-219 경위)
_J13 = {f'BT-{n}' for n in range(58, 66)}; DAY13 |= _J13; LATE_FIRST.update({k: 'BT-58' for k in _J13})
_K13 = {'BT-66', 'BT-67', 'BT-68'}; DAY13 |= _K13; LATE_FIRST.update({k: 'BT-66' for k in _K13})  # 2026-12-13 1차 통합 시나리오에서 찾은 작업 빈 곳 (handoff/orig_2026-12-13-batjob2.md)  # 2026-12-13 1차 배치 작업 목록 다시 맞추기 (handoff/orig_2026-12-13-batjob.md, 경위·질문 목록은 BT-58 경위)
_F13 = {'PM-153', 'CL-103'}; DAY13 |= _F13; LATE_FIRST.update({'PM-153': 'PM-153', 'CL-103': '전시 PM-153'})  # 2026-12-13 프론트엔드 구현이 앞서 간 설계 반영 (handoff/orig_2026-12-13-fe.md, 경위·질문 목록은 전시 PM-153 경위, PM-153은 리뷰 기록 끝)
DAY13 |= {'CL-104'}; LATE_FIRST['CL-104'] = '주문 OC-370'  # 2026-12-13 1차 청약철회 경로 (handoff/orig_2026-12-13-wdr.md, 경위·질문 목록은 주문 OC-370 경위)
_V13 = {'CL-105', 'CL-106'}; DAY13 |= _V13; LATE_FIRST.update({k: 'CL-105' for k in _V13})  # 2026-12-13 1차 처리방침·약관 내용 (handoff/orig_2026-12-13-priv.md, 경위·질문 목록은 CL-105 경위)
DAY15 = {'AD-52', 'AD-53'}; LATE_FIRST.update({k: 'AD-52' for k in DAY15})  # 2026-12-15 구현이 관리자 설계로 넘긴 일 (handoff/orig_2026-12-15-admimpl.md)
_A15 = {'NT-62', 'NT-63', 'BT-69'}; DAY15 |= _A15; LATE_FIRST.update({k: '회원 C-301' for k in _A15})  # 2026-12-15 광고 수신 처리 결과 통지 빈 곳 (handoff/orig_2026-12-15-adnotice.md, 경위·질문 목록은 회원 C-301 경위)
DAY17 = {'NT-64', 'BT-70'}; LATE_FIRST.update({'NT-64': '구현 결정 IM-600', 'BT-70': '구현 결정 IM-600'})  # 2026-12-17 1차 배치 작업 8개 구현 (handoff/orig_2026-12-17-batch.md)
DAY17 |= {'BT-71'}; LATE_FIRST['BT-71'] = '구현 결정 IM-632'  # 2026-12-17 재고 등급 기준 구현 (handoff/orig_2026-12-17-grade.md)
DAY17 |= {'BT-72', 'BT-73', 'BT-74'}; LATE_FIRST.update({k: '구현 결정 IM-650' for k in ('BT-72', 'BT-73', 'BT-74')})  # 2026-12-17 배치 운영 칸 구현 (handoff/orig_2026-12-17-excelbatch.md)
DAY17 |= {'BT-75'}; LATE_FIRST['BT-75'] = '구현 결정 IM-670'  # 2026-12-17 회원 수동 등급 구현 (handoff/orig_2026-12-17-mgrade.md)
DAY18 = {'BT-76', 'BT-77'}  # 2026-12-18 1차 재고 보관 정리 (handoff/orig_2026-12-18-invpurge.md, 경위·질문 목록은 BT-76 자신)
LATE_FIRST['BT-77'] = '구현 결정 IM-746'  # 2026-12-18 상품 보관 정리 구현 (handoff/orig_2026-12-18-prdpurge.md)
DAY19 = {'NT-65', 'NT-66'}; LATE_FIRST.update({k: '구현 결정 IM-821' for k in DAY19})  # 2026-12-19 출고 확정 무효 구현 (handoff/orig_2026-12-19-void.md)
DAY19 |= {'BT-80'}; LATE_FIRST['BT-80'] = '구현 결정 IM-859'  # 2026-12-19 탈퇴 회원 주문 분리 보관 (handoff/orig_2026-12-19-archive.md)
DAY19 |= {'NT-69', 'BT-79'}; LATE_FIRST.update({k: '구현 결정 IM-851' for k in ('NT-69', 'BT-79')})  # 2026-12-19 재판매 의심 자동 보류 구현 (handoff/orig_2026-12-19-small.md)
DAY19 |= {'NT-70'}; LATE_FIRST['NT-70'] = '구현 결정 IM-866'  # 2026-12-19 배송 지연 안내 구현 (handoff/orig_2026-12-19-dlv3.md)
DAY19 |= {'AD-54', 'BT-78', 'NT-67', 'NT-68'}; LATE_FIRST.update({k: '시스템 결정 SY-80' for k in ('AD-54', 'BT-78', 'NT-67', 'NT-68')})  # 2026-12-19 1차 경계 질문 (handoff/orig_2026-12-19-p1close.md)
DAY19 |= {'AD-55', 'NT-71'}; LATE_FIRST.update({'AD-55': '구현 결정 IM-882', 'NT-71': '결제 컬럼 검토 결정 PYC-228'})  # 2026-12-19 고객 요청 처리, 1차 결제 범위 (choineiu24)
DAY19 |= {'WC-273'}; LATE_FIRST['WC-273'] = '상품 결정 PC-362'  # 2026-12-19 1차 물리명 8건 맞추기 (handoff/orig_2026-12-19-names.md)
DAY25 = {'BT-81'}  # 2026-12-25 저장 용량 관제 (docs/아키텍처고도화/저장용량_관제_설계.md)
DAY20 = {'CM-57'} | {f'CL-{n}' for n in range(107, 117)}; LATE_FIRST.update({f'CL-{n}': 'CL-107' for n in range(107, 117)})  # 2026-12-20 1차 고객 반품 신청 (handoff/orig_2026-12-20-return.md).
# DAY20의 CM-57:  # 2026-12-20 배포 전 명명 표준화의 코드 문자열 변경 (handoff/orig_2026-12-20-cm57.md)
DAY16 = {'CM-56'}; LATE_FIRST['CM-56'] = 'CM-56'  # 2026-12-16 공통코드·정책값 구현 (handoff/orig_2026-12-16-code.md, bellashoes24 계정 질문)
DAY8 = {f'PM-{n}' for n in range(101, 148)} | {f'CL-{n}' for n in range(43, 92)}  # 2026-12-08 리뷰 설계 (PM-101~PM-147), 고객센터 설계 (CL-43~CL-91, CL-86~CL-91은 법률 검토)
DAY7 = {'BT-44', 'WC-13', 'BT-45', 'CM-34', 'CM-35', 'CM-36', 'CM-37'} | {f'PM-{n}' for n in range(50, 101)}  # 2026-12-07 통합 뒤 넘김 정리 (질문 원문 handoff/orig_2026-12-07.md, 질문 목록은 각 결정 경위)
LATE_FIRST.update({'BT-44': 'BT-44', 'WC-13': 'WC-13', 'BT-45': 'BT-45', 'CM-34': 'CM-34', 'CM-35': 'CM-34', 'CM-36': 'CM-36', 'CM-37': 'CM-36'})  # CM-36~CM-37 질문 원문 handoff/orig_2026-12-07c.md  # BT-45·CM-34~CM-35 질문 원문 handoff/orig_2026-12-07b.md
CSS = open(os.path.join(HERE, '..', 'ord', 'style.css'), encoding='utf-8').read().replace('size: A4 landscape', 'size: A4')
CSS += ('\ncode { overflow-wrap:anywhere; } .md td { overflow-wrap:anywhere; } .md table { margin:4px 0 6px; } .md ul { margin:2px 0 2px 16px; padding:0; } '
        '.md h3, .md h4 { font-size:9.6pt; margin:8px 0 3px; font-weight:400; color:#1f4e79; }')


def il(s):
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x.replace('&lt;br&gt;', '<br>') for i, x in enumerate(p))
    s = re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', s)
    s = re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
    return s


def il_plain(s):  # 관리자·배치·알림·WMS 전체 기록과 같게 줄바꿈을 <br>로 (굵게 표기 없음)
    s = html.escape(str(s)); p = s.split('`')
    s = ''.join(f'<code>{x}</code>' if i % 2 else x.replace('&lt;br&gt;', '<br>') for i, x in enumerate(p))
    s = re.sub(r'\[(확인 필요[^\]]*)\]', r'<span class="warn">[\1]</span>', s)
    return s.replace('\n', '<br>')


def md(text):  # 공통코드 질문 원문 마크다운 (common/col_review.py의 md와 같음)
    out = []; lines = text.split('\n'); i = 0
    while i < len(lines):
        l = lines[i]
        if l.startswith('|'):
            rows = []
            while i < len(lines) and lines[i].startswith('|'):
                rows.append([x.strip() for x in lines[i].strip().strip('|').split(' | ')]); i += 1
            t = '<table>' + '<tr>' + ''.join(f'<th>{il(x)}</th>' for x in rows[0]) + '</tr>'
            t += ''.join('<tr>' + ''.join(f'<td>{il(x)}</td>' for x in r) + '</tr>' for r in rows[2:])
            out.append(t + '</table>'); continue
        m = re.match(r'^( *)- (.*)$', l)
        if m:
            items = []
            while i < len(lines):
                m = re.match(r'^( *)- (.*)$', lines[i])
                if not m: break
                items.append((len(m.group(1)) // 2, m.group(2))); i += 1
            s = ''; d = -1
            for lv, x in items:
                while d < lv: s += '<ul>'; d += 1
                while d > lv: s += '</ul>'; d -= 1
                s += f'<li>{il(x)}</li>'
            out.append(s + '</ul>' * (d + 1)); continue
        m = re.match(r'^(#{1,4}) (.*)$', l)
        if m: out.append(f'<h4>{il(m.group(2))}</h4>')
        elif l.strip() == '---': out.append('<hr>')
        elif l.strip(): out.append(f'<p style="margin:3px 0">{il(l)}</p>')
        i += 1
    return '<div class="md">' + ''.join(out) + '</div>'


def load(dom):
    d = os.path.join(HERE, '..', dom)
    sys.path.insert(0, d)
    sp = importlib.util.spec_from_file_location(f'{dom}_col_review', os.path.join(d, 'col_review.py'))
    m = importlib.util.module_from_spec(sp); sp.loader.exec_module(m)
    return m


def one(c, changed, is_md):
    no, ti, tg, why, opts, rec, rs, sel, ans, ref = c
    f = il if is_md else il_plain
    b = [f'<h2 class="t">{no}. {f(ti)}</h2>']
    if no in changed:
        b.append(f'<div class="box" style="border-color:#c00;color:#900">변경 안내: {f(changed[no])}</div>')
    b.append(f'<table class="info"><tr><td>대상</td><td>{f(tg)}</td></tr><tr><td>{"경위·질문 원문" if is_md else "경위"}</td><td>{md(why) if is_md else f(why)}</td></tr></table>')
    b.append('<table><tr><th style="width:44px">선택지</th><th>방식</th><th>장점</th><th>단점</th></tr>')
    for (l, m_, p, n) in opts:
        st = ' style="background:#e3eefb"' if l == sel else ''
        b.append(f'<tr{st}><td class="n"{" style=font-weight:700" if l == rec else ""}>{l}</td><td>{f(m_)}</td><td>{f(p)}</td><td>{f(n)}</td></tr>')
    b.append(f'</table><p><b>추천: {rec}.</b> {f(rs)}</p>')
    b.append(f'<table class="info"><tr><td>선택</td><td>{sel or "답변 전"}</td></tr><tr><td>사용자 답변</td><td>{f(ans)}</td></tr><tr><td>반영</td><td>{f(ref)}</td></tr></table>')
    return ''.join(b)


def main(dom, out):
    pre, doc, px, late = DOM[dom]
    m = load(dom)
    changed = getattr(m, 'CHANGED', {})
    first = m.C[0][0]
    os.makedirs(out, exist_ok=True)
    names = []
    for c in m.C:
        no, ti = c[0], c[1]
        n = f"{pre}결정_{px}-{int(no.split('-')[1]):02d}_{re.sub(r'[^0-9A-Za-z가-힣]', '', ti)}"
        day = '2026-12-25' if no in DAY25 else '2026-12-20' if no in DAY20 else '2026-12-19' if no in DAY19 else '2026-12-18' if no in DAY18 else '2026-12-17' if no in DAY17 else '2026-12-16' if no in DAY16 else '2026-12-15' if no in DAY15 else '2026-12-13' if no in DAY13 else '2026-12-12' if no in DAY12 else '2026-12-10' if no in DAY10 else '2026-12-08' if no in DAY8 else '2026-12-07' if no in DAY7 else '2026-12-06' if no in late else '2026-12-05'
        if dom in ('stl', 'sou'): day = m.DAY[m.GROUP_OF[no]]
        meta = f'자체 브랜드 패션 온라인몰 DB 설계 · MySQL 8.4 LTS · {doc} 결정 · {day} 대화로 결정'
        f0 = LATE_FIRST.get(no, first)
        if dom in ('clm', 'prm', 'dsp', 'rvw', 'cs', 'stl', 'sou'):  # 그룹마다 첫 결정 경위에 그룹 메시지 앞부분, CL-1에 패턴 검토·전체 질문 목록 (clm/col_review.py)
            f0 = m._first[m.GROUP_OF[no]] if no in m.GROUP_OF else LATE_FIRST[no]  # 넘김 받기 결정은 GROUP_OF 밖
        box = ('질문과 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. '
               f'굵은 기호가 추천안, 파란 행이 고른 안이다. 패턴 검토와 같은 그룹의 질문 목록 원문은 {f0} 경위 칸(같은 폴더의 {f0} PDF)에 있다.')
        if dom in ('clm', 'prm', 'dsp', 'rvw', 'cs', 'stl', 'sou'):
            box = ('질문과 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. 굵은 기호가 추천안, 파란 행이 고른 안이다. '
                   f'패턴 검토 원문과 전체 질문 목록은 {first} 경위 칸, 이 그룹 질문 메시지의 앞부분은 {f0} 경위 칸(같은 폴더의 PDF)에 있다.')
        if dom in ('clm', 'prm', 'dsp', 'rvw', 'cs', 'stl', 'sou') and no not in m.GROUP_OF:
            box = ('질문과 선택지, 추천 이유는 당시 대화 원문 그대로이고, 반영은 답을 받은 뒤 알린 내용이다. 굵은 기호가 추천안, 파란 행이 고른 안이다. '
                   f'넘김 받기 질문의 경위와 질문 목록 원문은 {f0} 경위 칸(같은 폴더의 PDF)에 있다.')
            if f0.startswith('IC-'): box = box.replace('(같은 폴더의 PDF)', '(재고 결정 PDF)')
        if f0.startswith('WC-') and dom not in ('stl', 'sou', 'wms'): box = box.replace(f'(같은 폴더의 {f0} PDF)', f'(공급정산결정 폴더의 정산 {f0} PDF)')
        if f0 == 'DC-223': box = box.replace(f'{f0} 경위 칸(같은 폴더의 PDF)', '배송 DC-223 경위 칸(배송결정 폴더의 PDF)')
        if f0 == '회원 C-301': box = box.replace('회원 C-301 경위 칸(같은 폴더의 회원 C-301 PDF)', '회원 C-301 경위 칸(회원 컬럼 검토 결정 기록)')
        if f0 == '주문 OC-370': box = box.replace('주문 OC-370 경위 칸(같은 폴더의 PDF)', '주문 OC-370 경위 칸(주문 컬럼 검토 결정 기록)')
        if f0 == '전시 PM-153': box = box.replace('전시 PM-153 경위 칸(같은 폴더의 PDF)', '전시 PM-153 경위 칸(마케팅전시결정 폴더의 리뷰결정_PM-153 PDF)')
        if 'CL-96' in f0 and dom != 'cs': box = box.replace(f'(같은 폴더의 {f0} PDF)', '(고객지원결정 폴더의 고객센터 CL-96 PDF)').replace(f'{f0} 경위 칸(같은 폴더의 PDF)', '고객센터 CL-96 경위 칸(고객지원결정 폴더의 PDF)')
        body = f'<h1>{doc} 결정 {no}. {il_plain(ti)}</h1><div class="meta">{meta}</div><div class="box">{box}</div>' + (f'<div class="box" style="border-color:#c00;color:#900">변경 안내: {html.escape(changed[no])}</div>' if no in changed and dom in ('clm', 'cs') else '') + (m.one(c) if dom in ('clm', 'prm', 'dsp', 'rvw', 'cs', 'stl', 'sou') else one(c, changed, dom == 'common'))
        page = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>{doc} 결정 {no}. {html.escape(ti)}</title>'
                f'<style>{CSS} body{{font-size:9.4pt}} h2.t{{page-break-before:auto;margin-top:14px}}</style></head><body>{body}</body></html>')
        open(os.path.join(out, n + '.html'), 'w', encoding='utf-8').write(page)
        names.append(n)
    assert len(set(names)) == len(names)
    open(os.path.join(out, 'names.txt'), 'w', encoding='utf-8').write('\n'.join(names) + '\n')
    print(dom, len(names))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
