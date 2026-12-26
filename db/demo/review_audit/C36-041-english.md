# 고객 표시 영문 이름 제안

원본 위치·키·이름은 C36-041-names.md에서 대조한다. 아래 이름은 제안이며 상품·혜택·공지 이름을 일괄 변경하지 않았다.
이번 SQL에는 승인된 메인 문구와 전시 분류의 기존 영문 이름에서 `검수` 제거만 반영했다.
관리 전용 가격 요청·매입·공급사·정산·파일명·개인 이름은 고객용 상품 이름으로 번역하지 않는다.

|고객 표시 자료 / 원문(검수 접두어 생략)|자연스러운 영문 제안|
|---|---|
|PRD_STYLE 1 울 블렌드 싱글 코트|Wool-Blend Single-Breasted Coat|
|PRD_STYLE 2 캐시미어 라운드 니트|Cashmere Crewneck Sweater|
|PRD_STYLE 3 코튼 파자마 세트|Cotton Pajama Set|
|PRD_STYLE 4 코튼 파자마 상의|Cotton Pajama Top|
|PRD_STYLE 5 코튼 파자마 하의|Cotton Pajama Pants|
|제조사·수입자 (주)모노웨이브|Monowave Co., Ltd.|
|컬러 블랙 / 크림 / 네이비|Black / Cream / Navy|
|세트 구성 긴팔 상의 / 밴딩 팬츠|Long-Sleeve Top / Elastic-Waist Pants|
|원단 울 70 폴리아미드 30 멜톤|70% Wool, 30% Polyamide Melton|
|시험 기관 예시시험원 / KS K 0466|Sample Testing Institute / KS K 0466 (시연 기관임을 설명에서 유지)|
|고객 등급 플래티넘 / 사이즈 M|Platinum / M|
|정책 101 코트 20,000원 할인 쿠폰|₩20,000 Off Coats|
|정책 102 겨울 5,000원 쿠폰|₩5,000 Winter Coupon|
|정책 103 생일 무료배송 쿠폰|Birthday Free Shipping|
|정책 301 15만 원 이상 구매 시 에코백 증정|Complimentary Tote with Orders over ₩150,000|
|정책 104 코트 20% 즉시 할인|20% Off Coats|
|정책 105 파자마 상하의 함께 사면 10,000원 할인|Save ₩10,000 on a Pajama Set|
|정책 106 토스페이 결제 시 5,000원 할인|Save ₩5,000 with Toss Pay|
|정책 107 포토 리뷰 작성 시 2,000원 적립|Earn ₩2,000 for a Photo Review|
|정책 109 니트 10% 할인 쿠폰|10% Off Knitwear|
|정책 108 코트 60% 즉시 할인|60% Off Coats (승인 대기, 공개 금지)|
|정책 110 니트 50,000원 할인 쿠폰|₩50,000 Off Knitwear (입력 오류·중지 자료, 이름으로 정상화하지 않음)|
|묶음 그룹 상의 / 하의|Tops / Bottoms|
|쿠폰팩 1 플래티넘 이달의 쿠폰|Platinum Monthly Coupons|
|쿠폰팩 2 가입 환영 쿠폰|Welcome Coupons|
|전시 분류 여성 / 아우터 / 코트|Women / Outerwear / Coats|
|전시 분류 니트 / 홈웨어 / 라운지웨어|Knitwear / Homewear / Loungewear|
|기획전 501 블랙프라이데이 최대 40%|Black Friday: Up to 40% Off (실제 할인 근거 확인 필요)|
|기획전 502 아틀리에 캡슐|Atelier Capsule Collection|
|기획전 구역 MD 추천 / 아우터 / 블랙 에디션|The Edit / Outerwear / Black Edition|
|기존 메인 상품 줄 This week's picks|This Week’s Picks (이번 편성에서 교체됨)|
|기존 여성 상품 줄 Women's New In|Women’s New In|
|콘텐츠 1 출근룩 코디 5가지|Five Winter Workwear Looks|
|콘텐츠 2 캐시미어 니트 오래 입는 법|How to Care for Cashmere|
|공지 1 포토 리뷰 이벤트 당첨자 발표|Photo Review Event Winners|
|공지 2 개인정보 유출 사실 안내|Personal Data Breach Notice (시나리오 공지, 실제 사고로 오인하지 않게 공개 금지)|
|공지 3 리뷰 운영 정책|Review Guidelines|
|문의 1 코트 배송이 언제 오나요?|When Will My Coat Arrive?|
|문의 2 코트 단추가 깨져서 왔어요|My Coat Arrived with a Broken Button|
|문의 3 전화 상담: 주문 옵션 변경 가능 여부|Phone Enquiry: Changing an Order Option|
|문의 4 니트 어깨 너비가 궁금해요|What Is the Sweater’s Shoulder Width?|
|문의 5 이메일 문의: 니트 반품 회수 일정|Email Enquiry: Knitwear Return Collection|
|문의 6 상품평 사진에 제 얼굴이 나와요|My Face Appears in a Review Photo|
|문의 7 제 개인정보를 보고 싶어요|Request to Access My Personal Data|
|첨부 깨진_단추.jpg|broken_button.jpg (기존 파일 경로는 변경하지 않음)|
|응대 양식 배송 지연 안내|Delivery Delay Update (양식 제목은 관리용, 본문만 발송 가능)|

PAGE_NM(블랙프라이데이 메인·여성 메인·연말 메인·새해 메인·작성 중인 메인)은 관리용이며 고객 화면 제목과 다르다.
고객 화면 제목은 ITEM_TITLE_NM, SECTION_TITLE_NM, CUSTOMER_DISPLAY_NM와 메타 제목을 따로 확인한다.
