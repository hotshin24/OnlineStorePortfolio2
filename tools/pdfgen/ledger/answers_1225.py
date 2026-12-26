#!/usr/bin/env python3
"""12-25 사용자 답 → 고칠 기존 PDF와 원본의 대조표 (24번 세션).
사용: python3 tools/pdfgen/ledger/answers_1225.py   → docs/문서관리/승인답_PDF대조표_1225.tsv, 승인답_PDF대조_1225.md의 담당별 절(앞의 규칙과 끝의 검토 에이전트 표는 손으로 고침)
답과 고른 안의 원문은 docs/db/2-4차구현/01_승인묶음.md, 1차의 상태는 과제목록_1차안정화.tsv에서 읽는다. 어느 문서를 고칠지(G)는 손으로 적었다."""
import re
from pathlib import Path
R = Path(__file__).resolve().parents[3]

POLICY = {
 '회원': 'content.py', '상품': 'prd_content.py', '주문': 'ord_content.py', '결제': 'pay_content.py', '배송': 'dlv_content.py', '재고': 'inv_content.py',
 '마케팅': 'prm_content.py', '전시': 'dsp_content.py', '리뷰': 'rvw_content.py', '클레임': 'clm_content.py', '고객센터': 'cs_content.py',
 '창고': 'wms_content.py', '생산': 'sou_content.py', '정산': 'stl_content.py', '관리자': 'adm_content.py', '시스템': 'sys_content.py',
 '배치': 'bat_content.py', '알림': 'ntf_content.py', '통계': 'stat_content.py', '공통': 'common_content.py'}
PDF = {d: f'정책명세/{d}도메인_정책명세.pdf' for d in '회원 상품 주문 결제 배송 재고'.split()}
PDF.update({d: '정책명세/마케팅전시_정책명세.pdf' for d in '마케팅 전시 리뷰'.split()})
PDF.update({d: '정책명세/고객지원_정책명세.pdf' for d in '클레임 고객센터'.split()})
PDF.update({d: '정책명세/공급정산_정책명세.pdf' for d in '창고 생산 정산'.split()})
PDF.update({d: '정책명세/운영기반_정책명세.pdf' for d in '관리자 시스템 배치 알림 통계 공통'.split()})
DEF = {'회원': ('cols', '01_회원/회원'), '상품': ('prd', '02_상품/상품'), '주문': ('ord', '03_주문/주문'), '결제': ('pay', '04_결제/결제'),
 '재고': ('inv', '05_재고/재고'), '배송': ('dlv', '06_배송/배송'), '클레임': ('clm', '07_고객지원/고객지원'), '고객센터': ('cs', '07_고객지원/고객지원'),
 '마케팅': ('prm', '08_마케팅전시/마케팅전시'), '전시': ('dsp', '08_마케팅전시/마케팅전시'), '리뷰': ('rvw', '08_마케팅전시/마케팅전시'),
 '창고': ('wms', '09_공급정산/공급정산'), '생산': ('sou', '09_공급정산/공급정산'), '정산': ('stl', '09_공급정산/공급정산'), '알림': ('ntf', '10_운영기반/운영기반')}
S = {}
for k, src, pdf in [
 ('a결제', 'admin_payment.html', '관리자/관리자_결제_화면'), ('a주문', 'admin_order.html', '관리자/관리자_주문_화면'), ('a배송', 'admin_delivery.html', '관리자/관리자_배송_화면'),
 ('a출고', 'admin_shipment_work.html', '관리자/관리자_출고작업_화면'), ('a할인', 'admin_promotion.html', '관리자/관리자_프로모션_화면'), ('a회원', 'admin_member.html', '관리자/관리자_회원_화면'),
 ('a문의', 'admin_inquiry.html', '관리자/관리자_고객센터_화면'), ('a리뷰', 'admin_review.html', '관리자/관리자_리뷰_화면'), ('a전시', 'admin_display.html', '관리자/관리자_전시_화면'),
 ('a생산', 'admin_sourcing.html', '관리자/관리자_생산소싱_화면'), ('a창고', 'admin_warehouse.html', '관리자/관리자_창고_화면'), ('a정산', 'admin_settlement.html', '관리자/관리자_정산_화면'),
 ('a재고', 'admin_inventory.html', '관리자/관리자_재고_화면'), ('a입고', 'admin_inventory_inbound.html', '관리자/관리자_재고_입고_화면'), ('a상품', 'admin_product.html', '관리자/관리자_상품_화면'),
 ('a통계', 'admin_stat.html', '관리자/관리자_통계_화면'), ('a계정', 'admin_account.html', '관리자/관리자_계정_화면'),
 ('c주문서', 'order.html', '회원/주문서_화면'), ('c주문상세', 'order_detail.html', '회원/주문상세_화면'), ('c쿠폰', 'member_coupon.html', '회원/쿠폰_화면'),
 ('c계정', 'member_account.html', '회원/회원계정_화면'), ('c배송', 'member_delivery.html', '회원/배송조회_화면'), ('c반품안내', 'member_shipping_returns.html', '회원/배송반품안내_화면'),
 ('c상품', 'member_product.html', '회원/상품상세_화면'), ('c문의', 'member_inquiry.html', '회원/고객센터_화면'), ('c리뷰', 'member_review.html', '회원/리뷰_화면'),
 ('c전시', 'member_display.html', '회원/전시_화면'), ('c장바구니', 'cart.html', '회원/장바구니_화면'), ('c방침', 'member_privacy_terms.html', '회원/개인정보처리방침_화면'), ('c결제', 'payment.html', '회원/결제_화면'),
 ('t결제', 'frontend/admin_03_payments.html', '프론트엔드/관리자_03_결제_태그트리'), ('t주문', 'frontend/admin_02_orders.html', '프론트엔드/관리자_02_주문_태그트리'),
 ('t상품', 'frontend/admin_08_product_ops.html', '프론트엔드/관리자_08_상품처리_태그트리'), ('t이동', 'frontend/admin_06_moves.html', '프론트엔드/관리자_06_이동세트_태그트리'),
 ('t통계', 'frontend/admin_17_stats.html', '프론트엔드/관리자_17_통계_태그트리'), ('t반품', 'frontend/admin_35_returns.html', '프론트엔드/관리자_35_반품목록_태그트리'),
 ('t유출', 'frontend/admin_26_finish.html', '프론트엔드/관리자_26_1차마무리_태그트리'), ('t상세', 'frontend/customer_04_detail.html', '프론트엔드/고객_04_상품상세_태그트리'),
 ('t체크', 'frontend/customer_07_checkout.html', '프론트엔드/고객_07_체크아웃_태그트리'), ('t로그인', 'frontend/customer_06_login.html', '프론트엔드/고객_06_로그인가입_태그트리'),
 ('tAI', 'ai_review', 'AI서비스/AI서비스16개_화면_검토자료')]:
    S[k] = (src, pdf)

# (답 [공백으로 나눔, =뒤는 1차 과제], 차수, 정책 도메인, 정의서 도메인(칸·값이 바뀜), 화면, 그 밖)
# 그 밖: M 매뉴얼, A API 목록, B 배치 목록, V V파일 안내, P 정책값 목록, G 업무용어집, Q 권한표. 정의서가 바뀌면 ERD와 공통코드도
G = [
 ('STB-30 STB-44 STB-03 STB-08 STB-10 STB-65', 1, '', '', '', 'V'),
 ('STB-23·24=STB-23', 1, '주문 배송', '', 'a주문 c반품안내', 'M'),
 ('대기-55=STB-99 유출화면=STB-99 유출기한-1=STB-99 유출기한-2=STB-99', 1, '알림 고객센터', '알림', 't유출', 'M'),
 ('대기-28=STB-102 STB-42 환불화면=STB-42 대기-56=STB-110', 1, '주문 배송 결제', '', 'a주문 a출고 t주문 t반품 c주문상세', 'M A'),
 ('대기-23=STB-59 대기-30=STB-103', 1, '클레임 주문', '클레임', 't반품 c반품안내 c주문상세', 'M A'),
 ('대기-31=STB-104 대기-58=STB-109 대기-61=STB-109 이동불량=STB-109', 1, '재고', '재고', 'a입고 t이동', 'M A V'),
 ('대기-27=STB-105 대기-59=STB-110 재고풀기=STB-116', 1, '결제 주문 재고', '', 'a결제 t결제', 'M A B P'),
 ('대기-44=STB-106 대기-45=STB-107 사이즈안내=STB-115 사이즈수정=STB-115', 1, '상품', '', 'a상품 t상품 c상품 t상세', 'M A'),
 ('대기-12=STB-47 대기-57=STB-47', 1, '배송 주문', '', 'c주문서 t체크 c반품안내', 'M'),
 ('대기-43', 1, '관리자', '', 'a계정', 'M'),
 ('대기-42=STB-100', 1, '결제', '', '', ''),
 ('대기-33 C-329', 1, '회원', '회원', '', 'V'),
 ('STB-53', 1, '결제 클레임', '', '', ''),
 ('대기-60=STB-111 반품순위=STB-111', 1, '상품 통계', '', 'a통계 t통계', 'M V'),
 ('대기-53 대기-54', 2, '클레임', '클레임', 't반품', 'M'),
 ('원장권한=STB-117', 1, '재고 시스템', '', '', 'V'),
 ('DC-277=STB-114', 1, '주문 배송', '', 'c주문상세 c배송', 'M B P'),
 ('51', 1, '고객센터', '', 'c방침', ''),
 ('로그아웃토큰=STB-119 비밀번호-토큰=STB-119 계정분리=STB-118', 1, '회원', '', 't로그인 t체크', 'M'),
 ('34=STB-73', 1, '주문 결제', '', 'c반품안내', 'M'), ('36=STB-80', 1, '상품', '', '', ''),
 ('35', 1, '클레임', '', 'c반품안내', 'M'), ('48', 1, '회원', '', 'c방침', ''),
 ('19 20 25 41', 'AI', '', '', 'c방침', ''), ('IM-1356 IM-1357', 2, '배송', '', 'a배송', 'M'),
 ('PM-192 OC-391 PM-193 PM-195 PM-196 PM-197 PM-198 AD-62 PM-187 PM-189 PM-190 PM-194 쿠폰-3 PM-188 OC-392', 2, '마케팅 주문', '마케팅 주문', 'a할인 c쿠폰 c주문서', 'M P G'),
 ('IM-1358 IM-1359 IM-1360 IM-1361 IM-1362 IM-1363', 2, '마케팅', '', 'c쿠폰 c주문서', 'M A'),
 ('IM-1405 IM-1406 IM-1407 AD-59 AD-61', 2, '관리자 마케팅', '', 'a할인 a계정', 'M Q'),
 ('IM-1364 IM-1365', 2, '결제', '', 'c계정', 'M A'),
 ('C-324 C-316 C-325 AD-58 C-326 C-327 C-317 C-318 C-321 C-319 C-320 C-322 NS-124 NS-125 C-328 OC-390 C-330', 2, '회원', '회원', 'a회원 c계정', 'M P'),
 ('PYC-229 PYC-230 PYC-231 PYC-232 PYC-233 PYC-234 PYC-235 PYC-236 PYC-237 PYC-238 PYC-239 PYC-240 PYC-241 NS-119 NS-121 AD-60', 2, '결제', '결제', 'a결제 c결제', 'M P G'),
 ('OC-389 OC-393', 2, '주문', '주문', 'c장바구니', 'P'),
 ('DC-267 DC-269 DC-270 DC-271 DC-273 DC-274 DC-275 DC-280 CL-216 CL-217 CL-219 CL-220 AD-57 사고-1 배송추적회수화면 NS-120 49 NS-126 DC-278 DC-279', 2, '배송 클레임', '배송 클레임', 'a배송 c배송 c반품안내', 'M P G'),
 ('IC-550 IC-553 IC-554 WC-274 IC-604 IC-605', 2, '재고 창고', '재고 창고', 'a재고', ''), ('CM-58', 2, '마케팅 결제 배송 클레임 회원', '', '', 'P'), ('기준값-3차', 3, '전시 고객센터', '', '', 'P'), ('IM-1598=STB-109', 1, '주문', '', 'a주문 t주문', 'M A'), ('PYC-242', 1, '결제', '', 'a결제', 'M'), ('쿠폰-1', 2, '', '마케팅', '', ''),
 ('CL-209 CL-201 CL-211 CL-215 고객-임시 CL-204 CL-206 CL-221 CL-222 CL-223 CL-224 CL-225 CL-226', 3, '고객센터 배치', '고객센터', 'a문의 c문의', 'M P'),
 ('PM-432 PM-408 PM-413 PM-201 PM-202 PM-203 PM-200 PM-417 PM-419 PM-423 PM-431', 3, '리뷰 결제', '리뷰', 'a리뷰 c리뷰', 'M P'),
 ('C-402 알림시간 IM-1560 IM-1561 IM-1562 IM-1563', 3, '회원 알림', '회원', 'c상품 c계정', 'M P'), ('C-401 C-403 C-406 C-404 C-405', 3, '회원', '회원', 'a회원 c방침', 'P'),
 ('PM-406 PM-199 PM-401 IM-1564 IM-1565 IM-1566 검색-임시 PM-404', 3, '전시', '전시', 'a전시 c전시', 'M'), ('SY-101 SY-103', 3, '시스템', '', '', 'M'), ('PC-401 PC-403 PC-405', 3, '상품', '상품', 'a상품', ''),
 ('WC-435 WC-406 WC-415 WC-427 WC-407 WC-408 WC-411 WC-436 WC-437 WC-438 WC-409 WC-413 WC-414 WC-429 WC-410 WC-416 WC-417 WC-430 WC-434 NS-122 NS-123 업체반품칸 부대비줄번호 컬러로트승인칸 불량대금 합격간주 계좌표 지급건계좌칸 연락처유예 WC-428 WC-439 WC-440 WC-441 WC-442 50', 4, '생산 정산', '생산', 'a생산', 'M P G'),
 ('4차화면 IM-1408 IM-1409 IM-1410 IM-1590 IM-1591 IM-1592 IM-1593 IM-1594 IM-1595 IM-1596 IM-1597 해석1 해석2 해석3', 4, '생산', '', 'a생산', 'M'),
 ('WC-401 WC-402 WC-403 WC-404 WC-405 WC-412 늘어난칸 IC-601 IC-602 IC-603', 4, '창고 재고', '창고 재고', 'a창고', 'M P'),
 ('WC-418 WC-419 WC-420 WC-421 WC-422 WC-423 WC-425 WC-426 WC-431 WC-432 WC-433 WC-443 WC-444 WC-445 WC-446 WC-447 WC-450', 4, '정산', '정산', 'a정산', 'M P G'),
 ('252 253 켜기-음성 켜기-이미지 켜기-스타일 켜기-사이즈 켜기-운영 켜기-검증 켜기-매출 켜기-회의 켜기-시뮬 켜기-가격 켜기-상품 켜기-점검 켜기-시험 켜기-대회 켜기-문서 AI-114 AI-206 AI-226 대기-52 검토-1 검토-2 검토-3 검토-4 검토-5 검토-6 검토-7', 'AI', '', '', 'tAI', 'M'),
 ('PM-204 PM-205 PM-206 C-331', 2, '마케팅 회원 주문', '회원', 'a회원 c주문서', 'M A P'),
 ('C-332 C-333 C-334', 2, '회원 알림', '회원', 'a회원 c계정', 'M A P'), ('OC-394 OC-395', 2, '주문 회원', '주문', 'c주문서', 'M A'),
 ('스타일리스트-화면 이미지검색-화면 대회-화면 시뮬레이터-화면 회의실-화면 설계검토-화면', 'AI', '', '', 'tAI', 'M A'),
 ('IM-1568 IM-1569', 3, '전시', '', 'c전시', 'M A'), ('IM-1570 IM-1572 IM-1578', 3, '회원', '', 'c계정 c방침', 'M A'), ('IM-1571', 3, '상품', '', 'c상품 t상세', 'M A'),
 ('IM-1415 IM-1416 IM-1417 IM-1418', 3, '전시', '', 'a전시', 'M A'),
 ('IM-1599 IM-1600', 4, '생산', '', 'a생산', 'M A'), ('WC-452', 4, '정산 생산', '정산', 'a정산', 'M'),
 ('할인한도-1=STB-123 할인한도-2=STB-123 할인한도-화면=STB-123 할인한도-3=STB-123 할인한도-4=STB-123 할인한도-5=STB-123 할인한도-표=STB-123 할인한도-6=STB-123', 1, '상품', '상품', 'a상품 t상품', 'M A P'), ('숨긴상품', 1, '상품 주문', '', 'a상품', 'M'),
 ('C-335 C-336', 2, '회원 주문', '회원', 'a회원 c주문서', 'M P'), ('C-337', 2, '회원', '회원', 'a회원', 'M'),
 ('DC-281 DC-282 DC-283 사고승인화면-1', 2, '배송', '배송', 'a배송', 'M'), ('단종컬러-1', 1, '상품', '', 'c상품 t상세', 'M'), ('상품평-바뀐화면', 3, '리뷰', '', 'c리뷰 a리뷰', 'M'), ('IM-1366', 2, '배송', '', 'a배송', 'M A'),
 ('치수-한계 치수-글 사이즈-화면', 'AI', '', '', 'tAI c방침', 'M'), ('장바구니-화면', 2, '주문', '', 'c장바구니', 'M A'), ('WC-455', 4, '생산 정산', '정산', 'a정산', 'M'), ('WC-456', 4, '생산 정산 관리자', '', 'a생산', 'M'), ('AI-141', 'AI', '', '', 'tAI', 'M'), ('WC-453 WC-454', 4, '생산 정산', '생산', 'a생산 a정산', 'M G'),
 ('PYC-244 PYC-245 PYC-246 PYC-247 PYC-248 PYC-249 PYC-250 적립금소멸-1', 2, '결제 회원', '결제', 'c계정', 'M G'), ('C-338 C-340 C-339 C-341 C-342', 2, '회원', '회원', 'a회원', 'M P'), ('CM-59=STB-127 CM-61=STB-127', 1, '공통', '', '', 'M A P'), ('CM-60=STB-126', 1, '주문', '주문', 'c주문상세', 'M P B'), ('NS-127 NS-128 NS-129', 2, '공통 알림', '', '', 'P'),
 ('IM-1420', 3, '상품', '', 'a상품', 'M A'), ('IM-1421 IM-1422', 3, '리뷰 고객센터', '', 'a리뷰 a문의', 'M A'),
 ('OC-396=STB-126 OC-397=STB-126 OC-398=STB-126 OC-399=STB-126 OC-400=STB-126', 1, '주문', '주문', 'c주문상세', 'M B'), ('IM-1601=STB-121', 1, '재고', '', 'a재고', 'M A'), ('PM-207', 3, '전시', '전시', 'a전시 c전시', ''), ('고객센터-제안', 3, '고객센터 리뷰', '', 'a문의', 'M P'),
 ('PC-406', 3, '상품', '상품', 'a상품 c상품', 'M A'), ('CL-228 CL-229', 3, '고객센터', '고객센터', 'a문의', 'M P'), ('안전-1', '없음', '', '', '', ''),
 ('AI메뉴-1 AI메뉴-2 AI메뉴-3 AI메뉴-4 AI-표지', 'AI', '', '', 'tAI', 'M'), ('CL-230', 2, '클레임', '클레임', 'c반품안내', 'M P'), ('CL-231', 3, '고객센터', '고객센터', 'a문의', 'M P'),
 ('PYC-251 PYC-252 PYC-253 PYC-254 PYC-255', 2, '결제 주문', '결제', 'c주문서 a결제', 'M A P'), ('C-343', 2, '회원', '회원', 'a회원', 'M'), ('AD-63', 2, '관리자 재고', '', '', 'M'), ('NS-130', 2, '공통', '', '', 'P'), ('C-407', 3, '회원', '회원', 'c계정', 'M P'),
 ('상품평-화면-2', 3, '리뷰', '', 'c리뷰', 'M'), ('IM-1423', 2, '배송', '', 'a배송', 'M A'), ('IM-1602', 4, '정산', '', 'a정산', 'M A'), ('IM-1603', 4, '정산', '정산', 'a정산', 'M A'), ('IM-1604 IM-1605 IM-1606', 4, '정산', '정산', 'a정산', 'M'),
 ('WC-424', 4, '정산', '', 'a정산', ''), ('AD-56 PM-422 PM-424 PM-433 IM-1400 IM-1401', 3, '리뷰 관리자', '리뷰', 'a리뷰', 'M Q'), ('DC-268 DC-272 IM-1402 IM-1403 IM-1404', 2, '배송', '배송', 'a배송', 'M'),
 ('PM-407 PM-409 PM-410 PM-412 PM-430 PM-425 PM-427 PM-416 PM-434 PM-436 PM-435 PM-428 PM-429 PM-414 PM-415 PM-418 PM-420 PM-421 PM-426', 3, '리뷰', '리뷰', 'c리뷰 a리뷰', 'M P'), ('IM-1350 IM-1351 IM-1352 IM-1353 IM-1354 IM-1355', 3, '리뷰', '', 'c리뷰', 'M'),
 ('AD-64 C-350 NS-131', 2, '회원 관리자', '회원', 'a회원', 'M P Q'), ('C-408 C-409', 3, '회원', '회원', 'a회원', 'M'), ('CL-232', 3, '고객센터', '고객센터', 'a문의', 'M P'), ('PC-407', 3, '상품', '상품', 'c상품 a상품', 'M'),
 ('IM-1367 결제수단할인-화면', 2, '주문', '', 'c주문서', 'M'), ('환불-시험', 1, '결제', '', '', ''), ('맥북부하화면-1', 1, '', '', '', ''),
 ('F-185', 1, '', '', 'c장바구니', 'M'), ('WC-457', 4, '생산 공통', '', 'a생산', 'P'), ('CL-233', 2, '클레임 주문', '클레임', 'c반품안내', ''), ('IM-1607', 4, '생산 정산', '', 'a생산', 'M A'),
 ('IM-1411 IM-1412', 3, '고객센터', '', 'a문의', 'M'), ('IM-1413 IM-1414', 3, '전시', '', 'a전시', 'M'), ('IM-1567', 3, '고객센터', '', 'c문의', 'M'),
 ('WC-458', 4, '정산', '정산', 'a정산', 'P'), ('개인화글-1 개인화글-2 개인화글-3', 3, '회원', '', 'c계정', 'M'), ('IM-1424', 3, '전시', '', 'a전시', 'M'), ('메인편성화면-1', 3, '전시', '', 'a전시', 'M'), ('C-351 NS-132', 2, '회원 공통', '회원', 'a회원', 'M P'),
 ('IM-1425', 2, '클레임', '클레임', 'a배송', 'M A'), ('IM-1426', 3, '상품', '상품', 'a상품', 'M'), ('WC-459 WC-460 WC-461 WC-463 WC-464', 4, '정산', '정산', 'a정산', 'M'), ('WC-462', 4, '정산 결제', '결제', '', ''), ('IM-1579', 3, '회원', '', 'c계정', 'M A'),
 ('CL-234', 2, '클레임 배송', '클레임', 'c반품안내', 'M P B'), ('AI-142', 'AI', '', '', 'tAI', 'M'), ('검색임베딩-1 검색임베딩-2', 'AI', '', '', 'tAI', ''), ('STB-134', 1, '', '', '', ''),
 ('시연설정-1 크레딧-1 크레딧-2 크레딧-3 지침-1', 1, '', '', '', ''),
 ('배송비-1=STB-141 배송비-2=STB-141', 1, '주문 결제', '', 'a주문 c반품안내 t반품', 'M'),
 ('유료-1', 'AI', '', '', '', ''),
 ('WC-474', 4, '정산 배송', '정산 배송', 'a정산', 'M P G'), ('PYC-256', 2, '결제', '결제', 'c계정', 'M A'), ('C-352', 2, '회원', '회원', 'a회원', 'M P A'),
 ('WC-470 WC-471 WC-472 WC-473', 4, '클레임 정산', '클레임 정산', 'a정산', 'M P G'),
 ('WC-465 WC-466 WC-467 WC-468 WC-469', 4, '정산', '정산', 'a정산', 'M P'), ('검색재정렬-1', 'AI', '', '', 'tAI', ''),
 ('배포-1=STB-129', 1, '', '', '', 'B'),
 ('WC-448', 4, '창고 재고', '창고 재고', 'a창고', 'M'), ('WC-449 WC-451', 4, '생산 정산', '생산 정산', 'a생산 a정산', 'M G'), ('기준값-4차', 4, '생산 창고 정산', '', '', 'P'),
 ('CL-227', 3, '고객센터', '', 'c문의', 'M P'), ('검색-방식', 3, '상품', '', '', 'V'),
 ('8-3=STB-120 8-4', 1, '주문', '', 'c주문서', ''), ('8-20=STB-121', 1, '재고', '', 'a재고', 'M'), ('8-30=STB-122', 1, '상품', '', '', ''),
 ('8-32=STB-123', 1, '상품', '', 'a상품 t상품', 'M A P'), ('PYC-243', 1, '결제', '', 'a결제 t결제', 'M'),
 ('IM-1573 IM-1574', 3, '고객센터', '', 'c문의 c방침', 'M A'), ('IM-1575 IM-1576', 3, '전시', '', 'c전시', 'M A'), ('IM-1577', 3, '회원', '', 'c상품 c방침', 'M'),
 ('IM-1419', 3, '고객센터 통계', '', 'a문의', 'M A'), ('답글-화면 답글-숨김', 3, '리뷰', '리뷰', 'a리뷰 c리뷰', 'M A'), ('사고승인-1', 2, '배송', '배송', 'a배송', 'M A'),
 ('취향연동-1 취향연동-2 후기-2 후기-3 후기-4 후기-5 후기-6 후기-7', 'AI', '', '', 'tAI', 'M A P'),
 ('관제-1', '관제', '', '', '', 'M'),
 ('인프라-1 홈서버키 작업DB 홈C정리 정리-1 대기-22 홈서버-디스크 공개정리', '없음', '', '', '', ''),
]
# 과제목록보다 먼저 아는 것. main에 오른 답 (여덟 번째 묶음 bc245980e, 3번이 알리고 24번이 V 파일과 AfterRelease를 확인). 8-4는 지금 코드가 답과 같음
ON_MAIN = set('STB-30 STB-44 STB-08 대기-23 대기-30 대기-31 대기-27 대기-59 대기-44 대기-45 대기-57 8-3 8-4'.split())
CODE = {**{d: '마케팅전시' for d in '마케팅 전시 리뷰'.split()}, **{d: '고객지원' for d in '클레임 고객센터'.split()}, **{d: '공급정산' for d in '창고 생산 정산'.split()}, **{d: '운영기반' for d in '관리자 시스템 배치 알림 통계 공통'.split()}}
OWN_P = {1: '8번', 2: '8번', 3: '9번', 4: '10번'}
OWN_S = {'a생산': '30번', 'a정산': '30번', 'a결제': '30번', 't결제': '30번', 'a창고': '30번', 'a할인': '22번', 'a문의': '22번', 'a전시': '22번', 'a리뷰': '22번',
 'a배송': '13번', 't유출': '13번', 'tAI': '12번', 'c쿠폰': '21번', 'c주문서': '21번', 'c배송': '21번', 'c리뷰': '21번', 'c문의': '29번', 'c전시': '29번'}
ETC = {'M': ('tools/pdfgen/manual', '메뉴얼 3권', '11번'), 'A': ('tools/pdfgen/api', 'API/운영_API_목록.pdf', '3번'),
 'B': ('tools/pdfgen/bat, api/batch.py', 'API/자동_배치_작업.pdf', '3번'), 'V': ('db/migration, impl/vfiles.py', '구현/V파일_안내.pdf', '2번'),
 'P': ('tools/pdfgen/common/policy_list.py, util/policy_range.py', '정책명세/정책값_목록.pdf', '2번'), 'G': ('tools/pdfgen/glossary', '용어집/업무용어집.pdf', '8번'),
 'Q': ('tools/pdfgen/adm/data.py', '정책명세/운영기반_정책명세.pdf (권한표)', '2번')}


# 01_승인묶음.md의 "확정된 것" 표와 07시대의 짧은 답("407 a")은 모양이 달라 손으로 옮겼다. 답_빠짐점검(missing.py)이 찾음
EARLY = [('06:30', 'AD-56 PM-422 PM-424', 'A'), ('06:38', 'DC-268', 'A'), ('06:44', 'IM-1400 IM-1401 IM-1402 IM-1403 IM-1404 PM-433', 'A'), ('07:30', 'PM-407 PM-409 PM-410 PM-412 PM-430 PM-416 PM-425 PM-427', 'A'),
         ('07:35', 'PM-414 PM-418 PM-420 PM-421 PM-426 IM-1350 IM-1351 IM-1352 IM-1353 IM-1354 IM-1355', 'A'), ('07:35', 'PM-415', '조건부 A'), ('07:43', 'PM-434 PM-435 PM-436 PM-428 DC-272', 'A'), ('07:43', 'PM-429', '수정 C')]


def stb_state():
    d = {}
    for l in (R / 'docs/db/stabilization/과제목록_1차안정화.tsv').read_text().split('\n')[1:]:
        c = l.split('\t')
        if len(c) > 10: d[c[0]] = c[10]
    return d


def answers(known):
    """원문에서 (답한 때, 답, 고른 안)"""
    out, when, last = [(w, k, p) for w, ks, p in EARLY for k in ks.split()], None, ''
    for l in (R / 'docs/db/2-4차구현/01_승인묶음.md').read_text().split('\n'):
        e = re.match(r'^#+ .*?12-25 (저녁|밤|\d\d시)', l)   # 시각을 적지 않은 제목
        if e: when = '19:00'; continue
        h = re.match(r'^#+ .*?12-25 (\d\d:\d\d)', l)
        if h:
            when = h[1]
            if '환불화면 A' in l: out.append((when, '환불화면', 'A'))
            if '(배포-1)' in l: out.append((when, '배포-1', 'A'))
            continue
        if not when: continue
        s = l.lstrip('> -').strip().replace('숨긴 상품 A', '숨긴상품 A')
        g = re.match(r'^(.+?)[은는] 모두 A로 진행한다', s)   # "가, 나, IM-1602~1606은 모두 A로 진행한다"
        if g:
            for x in re.split(r',\s*', g[1]):
                r = re.match(r'(.+-)(\d+)~(\d+)$', x)
                out += [(when, k, 'A') for k in ([r[1] + str(i) for i in range(int(r[2]), int(r[3]) + 1)] if r else [x])]
            continue
        if s.startswith('AI 메뉴는 6번의 PDF 기준으로'): out += [(when, 'AI메뉴-1', 'C'), (when, 'AI메뉴-2', '자리 2'), (when, 'AI메뉴-3', 'C')]; continue
        if '새로 추가된 C-409도 A로 승인한다' in s: out.append((when, 'C-409', 'A')); continue
        if s == 'AI-표지는 B안으로 한다.': out.append((when, 'AI-표지', 'B')); continue
        for it in re.split(r',\s*|(?<=[ABC])\. (?=\S+? (?:조건부 |수정 )?[ABC](?:[,.]|$))', s):
            g = re.match(r'^([A-Z]+-)(\d+)~(\d+) 모두 ([ABC])로 ', it.strip())
            if g: out += [(when, g[1] + str(i), g[4]) for i in range(int(g[2]), int(g[3]) + 1)]; continue
            m = re.match(r'^(\S+?)(?: 방향)? ((?:조건부 |수정 )?[ABC](?:\+[^,.]*)?)(?=[.로:]|를 승인|$)', it.strip()) or re.match(r'^(\S+?) (기존 승인 유지)', it.strip())
            if not m: continue
            k = m[1]
            if when == '08:14' and k in ('1356', '1357'): k = 'IM-' + k
            if '·' in k and re.fullmatch(r'[A-Z]+-\d+·[A-Z]+-\d+', k):
                out += [(when, x, m[2].strip()) for x in k.split('·')]; continue
            if k.isdigit():
                pre = re.match(r'(대기-|IM-|WC-|CL-|NS-)', last)
                if pre and pre[1] + k in known: k = pre[1] + k
            last = k
            if when == '11:33': k = {'CL-219': 'CL-221', 'CL-220': 'CL-222', 'PM-404': 'PM-199'}.get(k, k)   # 번호가 겹쳐 옮김 (01_승인묶음.md)
            if when == '13:13' and k == 'PM-204': k = 'PM-207'   # 12:13의 PM-204(임직원 할인율)와 번호가 겹쳐 옮김
            if k in known or ',' in s or re.match(r'(IM|WC|CL|NS|PM|PC|DC|OC|IC|CM|SY|AD|C|PYC|AI|STB|대기)-\d+$', k): out.append((when, k, m[2].strip()))
    last = {}   # 같은 번호에 두 번 답했으면 나중 답 (OC-392는 조건부 A 뒤에 B로 확정)
    for o in out:
        if o[2] != '기존 승인 유지' or o[1] not in last: last[o[1]] = o
    return [o for o in out if last[o[1]] is o]


def main():
    st, by = stb_state(), {}
    for ids, n, pol, df, scr, etc in G:
        for x in ids.split():
            k, _, stb = x.partition('=')
            by[k] = (n, pol.split(), df.split(), scr.split(), etc.split(), stb or (k if k.startswith('STB-') else ''))
    rows, miss, seen = [], [], set()
    for when, k, pick in answers(by):
        if k not in by: miss.append((when, k, pick)); continue
        if k in seen: continue
        seen.add(k); n, pol, df, scr, etc, stb = by[k]
        if n in ('없음', 0):
            rows.append([when, k, pick, '-', stb, '-', '고칠 PDF 없음 (자원, 운영)' if n else '이 답이 무엇인지 1번 확인', '', '', '', '']); continue
        s = st.get(stb, '')
        ok = n == 1 and (k in ON_MAIN or bool(re.match(r'^(\*\*)?(완료|닫음|고침, main에 있음|main 반영)', s)))
        word = ('확정 문서에 넣음' if ok else 'main에 오른 뒤에 넣음') if n == 1 else ('"승인, 검증 전"으로 구분' if n in ('AI', '관제') else f'"{n}차에서"로 구분')
        now = ('main에 있음' + (': 서버. 화면은 6번에 확인' if k == '대기-44' else ': 새로 저장하는 기록만. 이미 저장된 기록의 나라 이름은 아홉 번째 묶음' if k == '대기-45' else ': 결제 처리만. 24시간 뒤 재고 풀기는 아홉 번째 묶음' if k == '대기-27' else ': 1차 코드 그대로, 정책 문장만' if k == '8-4' else ': STB-69로 이미 있음 (IM-994)' if k == '8-3' else ' (bc245980e)')) if k in ON_MAIN and n == 1 else s.split(' / 이전')[0][:80] if s else ('과제 번호 없음, 확인 필요' if n == 1 else 'main 아님')
        T = [('정책명세', 'tools/pdfgen/policy/' + POLICY[p], PDF[p], '2번' if '운영기반' in PDF[p] else OWN_P[n]) for p in pol]
        T += [('정의서', f'tools/pdfgen/{DEF[d][0]}', f'테이블_컬럼/{DEF[d][1]}_컬럼정의서_검토용.pdf', '2번') for d in df]
        T += [('ERD', 'tools/pdfgen/erd/erd.py', 'ERD (docs/drawio, docs/mmd)', '2번')] if df else []
        T += [('공통코드', 'tools/pdfgen/ddl/codes.py, 도메인의 cmm.py (값 목록이 바뀔 때만)', '테이블_컬럼/11_공통/공통코드_SYS_CODE_' + CODE.get(d, d + '도메인') + '.pdf', '2번') for d in df if d not in ('주문',)]
        T += [('화면', 'tools/pdfgen/screen/' + S[x][0], f'화면/{S[x][1]}.pdf', OWN_S.get(x, '6번')) for x in scr]
        T += [('그 밖', *ETC[e]) for e in etc]
        for t in T or [('-', '', '고칠 현재 문서 없음 (결정 기록만)', '')]:
            rows.append([when, k, pick, f'{n}차' if isinstance(n, int) else n, stb, word, now, *t])
    head = '답한 때\t답\t고른 안\t차수\t1차 과제\t적는 말\t지금 상태\t갈래\t원본\tPDF (docs/pdf/)\t담당'
    (R / 'docs/문서관리/승인답_PDF대조표_1225.tsv').write_text(head + '\n' + '\n'.join('\t'.join(r) for r in rows) + '\n')
    print('답', len(seen), '줄', len(rows))
    print('표에 없는 답', miss)
    print('원문에서 못 찾은 것', sorted(set(by) - seen))
    print('없는 원본', {r[8] for r in rows if r[8].startswith('tools/') and ',' not in r[8] and not (R / r[8]).exists()})
    print('없는 PDF', {r[9] for r in rows if r[9].endswith('.pdf') and not (R / 'docs/pdf' / r[9]).exists()})



def by_owner():
    """담당별 절만 다시 쓴다"""
    by = {}
    for r in [l.split('\t') for l in (R / 'docs/문서관리/승인답_PDF대조표_1225.tsv').read_text().rstrip('\n').split('\n')][1:]:
        if r[10]: by.setdefault(r[10], {}).setdefault((r[9], r[8]), {}).setdefault(r[5], []).append(r[1])
    o = []
    for w in sorted(by, key=lambda x: int(x[:-1])):
        o.append(f'## {w}\n\n| 원본 | PDF | 지금 넣을 답 | `main` 뒤에 넣을 답 | "n차에서" 또는 "검증 전"으로 |\n|---|---|---|---|---|')
        for (pdf, src), d in by[w].items():
            now, aft = d.get('확정 문서에 넣음', []), d.get('main에 오른 뒤에 넣음', [])
            oth = '<br>'.join(k.split('"')[1] + ': ' + ', '.join(v) for k, v in d.items() if '"' in k)
            o.append(f"| `{src.replace('tools/pdfgen/', '')}` | {pdf} | {', '.join(now) or '-'} | {', '.join(aft) or '-'} | {oth or '-'} |")
        o.append('')
    p = R / 'docs/문서관리/승인답_PDF대조_1225.md'
    t = p.read_text()
    i, j = re.search(r'^## \d+번$', t, re.M).start(), t.index('## 설계 검토 에이전트')
    p.write_text(t[:i] + '\n'.join(o) + '\n' + t[j:])


if __name__ == '__main__':
    main()
    by_owner()
