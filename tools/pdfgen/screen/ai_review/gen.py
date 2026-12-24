#!/usr/bin/env python3
"""AI 서비스 16개의 화면 검토 자료 (6번 세션이 만들고 12번 세션이 관리). 단일 출처는 이 파일의 S. 서비스가 승인되면 그 state와 NOTE를 고치고 다시 만든다.
사용: python3 tools/pdfgen/screen/ai_review/gen.py <출력.html>  → docs/AI서비스검토/화면자료_6번.md도 함께 씀
PDF: swift tools/pdfgen/util/wkpdf.swift <출력.html> docs/pdf/화면/AI서비스/AI서비스16개_화면_검토자료.pdf landscape 12 12
사진: frontend/e2e/mock/review-shots.spec.ts (REVIEW_SHOTS=img 폴더, REVIEW_MEDIA=local-media/demo)"""
import base64, html, re, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
APPROVED = '서비스 설계 승인됨. 서버 코드는 main에 있음, 실제 AI 확인 전. 화면은 초안'
MADE, BRANCH, NONE = '화면 초안 있음', '화면 초안 있음 (브랜치에만)', '화면 없음 (글로 쓴 구성안만)'
NOTE = ('2026-12-24 밤 기준. **1번 상품 찾기는 서비스 설계가 승인됐고 서버 코드가 main에 있다. 실제 AI로는 아직 확인하지 않았다. 나머지 15개는 승인 전 검토용 초안이다.** 화면의 모양은 상품 찾기도 아직 확정이 아니다. '
        '사진의 질문, 답, 상품 이름, 숫자는 화면을 보이려고 지어낸 예시다. 실제 AI가 답한 것이 아니다.')

# 모두에게 같은 것
COMMON = [
    ('접수', '질문은 1,000자까지. Enter로 보내고 Shift+Enter로 줄을 바꾼다. 두 번 눌러도 한 번만 접수한다'),
    ('기다림', '"차례를 기다리는 중" → 서버가 알려 준 단계("재고를 읽는 중", 자료 몇 번 조회). 시간으로 만든 가짜 진행률은 없다'),
    ('취소', '도는 동안 [취소]. 서버가 취소로 바꾼 뒤에 취소로 보인다'),
    ('답', '다 만들어진 뒤 한 번에. 점선 상자와 글자 표지("AI 제안 · 확정 전", 고객은 "AI answer"). 가짜 모델이면 "가짜 모델 답 · 시험용"'),
    ('일부만 됨', '답과 함께 "답하지 못한 부분"을 보인다'),
    ('실패', '시간 초과, 한도, 붐빔, 거절마다 다른 문구와 [다시 묻기]'),
    ('새로고침', '같은 실행을 이어서 본다. 질문과 답은 30일 뒤 지워진다'),
    ('권한', '쓸 수 없는 도우미는 단추와 카드가 아예 나오지 않는다. 서버가 접수할 때 다시 확인한다'),
    ('접근성', '키보드만으로 쓸 수 있고, Esc로 닫으면 연 단추로 초점이 돌아간다. 색만으로 알리지 않는다. 390px 휴대폰에서 가로로 넘치지 않는다'),
]
COMMON_OK = ['관리자는 오른쪽 패널과 업무 화면 안 카드 (IM-1000 A)', '고객은 헤더 Ask와 상품 상세의 Find my size가 여는 옆 서랍 (IM-1001 A)', '진행 단계를 보이다가 답은 한 번에 (IM-1002 A)',
             '점선 상자와 "AI 제안" 표지, 저장은 사람이 (IM-1003 A, AI-5 C)', '고객은 로그인한 회원만 (AI-84 A)', '질문과 답은 30일 보관 (AI-80)']
COMMON_OPEN = ['고객 화면의 이름 "Shopping assistant"와 단추 "Ask"가 알맞은지', '서비스가 늘면 서랍의 탭이 5개까지 된다(찾기, 사이즈, 코디, 음성, 사진). 탭으로 계속 늘릴지, 한 입력 칸에서 알아서 나눌지',
               '관리자 패널에서 도우미를 사람이 고를지(지금), 질문을 보고 알아서 고를지']

def s(no, nm, who, state, **k):
    return dict(no=no, nm=nm, who=who, state=state, **k)

S = [
 s(1, '상품 찾기', '로그인한 고객', APPROVED, place='모든 쪽의 헤더 [Ask] → 옆 서랍의 첫 탭 "Find products"', kind='옆 서랍 (휴대폰은 거의 전체 화면)',
   flow=['헤더의 [Ask]를 누른다', '예시 질문을 누르거나 직접 쓴다', '"Checking products…"를 보며 기다린다 (취소할 수 있음)', '짧은 글과 상품 카드를 본다', '카드에서 색과 사이즈를 골라 담거나, 상품을 눌러 상세로 간다 (서랍은 닫힘)'],
   inp='영어나 한국어 문장 하나', out='짧은 글, 상품 카드 4개까지(가격과 품절은 서버 값. 사진의 화면은 6개까지이던 때의 초안), 출처', ops=['예시 질문', '보내기·취소·다시 묻기', '카드의 색·사이즈·Add to Bag', '처음부터 다시(Start over)'],
   ok=['헤더 Ask로 여는 옆 서랍 (IM-1001 A)', '조회만 하고 담기는 고객이 누름 (AI-5 C)', '소재와 상품 설명까지 찾고 상품끼리 비교 (AI-103 B+)', '예산처럼 꼭 지킬 조건은 풀지 않고, 바꾸려면 고객이 고름 (AI-104 B+)', '살 수 있는 상품만 (AI-105 B+)', '모호하면 질문과 선택 단추 (AI-106 B+)', '4개까지와 고른 까닭, 전체 건수, 더 보기, 정렬 (AI-107 B+)',
       '더 보기, 정렬, 분명한 조건 변경은 서버가 바로 찾음 (AI-108 B)', '조건과 보인 상품을 대화하는 30분 동안 이어 감. 구매 이력은 쓰지 않음 (AI-110 A)', '영어와 한국어로 답하고 상품명, 가격, 실측은 원본 그대로 (AI-111 C)'],
   mine=['탭 이름과 예시 문구 2개', '목록과 같은 큰 상품 카드를 한 줄에 하나씩', '상품을 누르면 서랍을 닫음'],
   open=['작은 카드의 모양: 다음 쪽 그림의 안이 괜찮은지', '작은 카드에서 바로 담게 할지, 상품 상세로 보내기만 할지',
         '아직 화면에 없는 것: 고른 까닭(서버는 보내지만 보이지 않음), 조건 줄, 건수, 선택 단추, 비교 표. 화면의 답을 받은 뒤 만든다', '예시 문구: 데모에 30만 원 아래 코트가 없어 예시대로 물으면 맞는 상품이 없다. 함께 고친다'],
   plan='find',
   img=[('01_시작', '시작'), ('01_찾는중', '찾는 중'), ('01_답', '답'), ('01_답_아래', '아래로 굴린 답: 카드 하나가 화면을 채움'), ('01_실패', '시간 초과'), ('01_로그인전', '로그인 전')]),
 s(2, '사이즈', '로그인한 고객', MADE, place='상품 상세의 수량 칸 옆 [Find my size] → 서랍의 "Find my size" 탭 (품번이 함께 감). 헤더 Ask에서 탭으로도', kind='옆 서랍',
   flow=['상품 상세에서 [Find my size]를 누른다', '가진 옷의 치수나 키·몸무게를 쓴다', '가까운 사이즈와 차이를 표로 본다', '서랍을 닫고 상세에서 사이즈를 직접 고른다'],
   inp='치수(cm) 또는 키·몸무게를 글로', out='추천 사이즈 한 줄, 사이즈별 실측과 차이 표, 주의할 점', ops=['예시 질문', '보내기·취소', '닫으면 [Find my size]로 초점'],
   ok=['상품 상세의 Find my size가 서랍을 엶 (IM-1001 A)'], mine=['답에서 사이즈를 바로 고르는 단추는 두지 않음', '키와 몸무게는 저장하지 않고 질문 글에만 남음(30일)'],
   open=['입력을 글로 받을지, 키·몸무게·가슴둘레 칸으로 받을지', '답에 "이 사이즈로 고르기" 단추를 둘지', '추천한 사이즈가 품절일 때 무엇을 보일지', '단추가 수량 칸에 붙어 있어 사이즈 단추 옆이 더 알맞은지'],
   img=[('02_진입', '상품 상세의 진입 단추'), ('02_답', '답')]),
 s(3, '스타일리스트와 코디 장바구니', '로그인한 고객', NONE, place='[안] 서랍의 새 탭 "Style me"', kind='[안] 옆 서랍',
   flow=['상황(출근, 데이트 등)과 예산을 고른다', 'AI가 2~6개로 코디를 만든다', '고객이 사이즈를 고르고 뺄 것을 뺀다', '합계를 보고 [모두 담기]를 누른다. 하나라도 안 되면 아무것도 담지 않고 알린다'],
   inp='상황, 원하는 느낌, 예산', out='코디 한 벌(상품, 색, 사이즈, 가격), 총액과 남은 예산', ops=['상황 고르기', '상품마다 사이즈·빼기', '모두 담기', '다른 코디 보기'],
   ok=['에이전트를 만든다는 것과 이름 (AI-96 A)', '주문은 고객이 (AI-97 A)'], mine=['코디 한 벌만 보임', '총액은 서버 값. 사이즈를 바꾸면 가격을 다시 읽음'],
   open=['코디를 한 벌 보일지 두세 벌을 견줄지', '이미 가진 옷이나 보던 상품에서 시작할 수 있게 할지', '진입 위치: 서랍 탭 / 상품 상세의 "이 옷과 어울리는 것" / 따로 한 쪽', '예산을 넘으면 무엇을 할지'], img=[]),
 s(4, '이미지 상품 검색', '로그인한 고객', NONE, place='[안] "Find products" 탭의 [Search with a photo]', kind='[안] 옆 서랍 안에서 사진 고르기 → 자르기 → 답',
   flow=['사진을 고른다', '외부 AI로 보낸다는 안내를 읽고 찾을 옷만 남게 자른다', '비슷한 상품을 본다'],
   inp='사진 한 장(JPEG, PNG, WebP), 덧붙이는 말', out='사진에서 본 것(종류, 색, 핏, 무늬), 비슷한 상품 카드, 같은 점과 다른 점', ops=['사진 고르기', '자르기(키보드로도)', '찾기·취소'],
   ok=['사진을 DB, 파일, 로그에 남기지 않음 (AI-101 A)'], mine=['보내기 전에 화면이 자르고 줄이며 위치 정보를 지움 (부품만 만듦, 화면에는 안 이음)', '새로고침하면 사진이 사라짐'],
   open=['휴대폰에서 바로 찍기도 받을지', '사람이 여럿인 사진을 어떻게 할지', '자르기를 꼭 거치게 할지', '진입 위치: 서랍 안 / 헤더의 카메라 단추 / 목록 쪽'], img=[]),
 s(5, '음성 쇼핑·주문', '로그인한 고객', BRANCH, place='[안] 서랍의 "Shop by voice" 탭 → 화면 아래에 붙는 음성 막대', kind='[안] 화면 아래 막대 (뒤 화면을 그대로 쓸 수 있음)',
   flow=['[Start shopping by voice]를 누른다 (마이크는 아직 꺼짐)', '[Start listening]을 누르고 한국어로 말한다', '알아들은 글과 상품을 본다. 고른 상품이 화면에서 강조된다', '"첫 번째 거 엠 사이즈"처럼 이어 말한다', '담고 나면 [Undo]로 되돌릴 수 있다', '체크아웃에서는 마이크가 꺼지고, 확인 창의 단추를 손으로 눌러야 주문된다'],
   inp='한국어 말 또는 글', out='글과 상품 카드(번호가 붙음), 화면 동작(강조, 색·사이즈 고르기, 담기), 소리로 읽어 주기', ops=['듣기 시작·멈춤', '글로 쓰기', '읽어 주기 켜기·끄기', '되돌리기', '끝내기'],
   ok=['한국어 (AI-99)', '음성 인식은 기기 안에서만, 안 되면 글 입력 (AI-98 A)', '확실할 때만 바로 담고 되돌리기 (AI-100 A)', '주문의 마지막 승인은 화면 단추 (AI-97 A)'],
   mine=['서랍이 아니라 아래 막대', '로그인, 가입, 결제, 내 계정 쪽에서는 마이크를 막음', '긴 숫자를 말하면 보내지 않고 지움', '15초 동안 말이 없으면 끔'],
   open=['막대가 화면의 절반을 차지하고 상품 사진이 잘린다. 크기와 상품 보이는 방식', '화면은 영문인데 말은 한국어다. 막대의 글자를 한국어로 할지', '진입 위치: 서랍 탭 / 헤더의 마이크 단추', '실제로 말을 알아듣는지 아직 확인하지 못했다. 합성한 소리로는 글이 나오지 않았다. 사람이 맥북에서 말해 봐야 하고, 안 되면 글 입력만 남는다', '처음 온 고객은 한국어 언어 자료를 먼저 내려받아야 한다(약 11초). 이 단계를 그대로 둘지'],
   img=[('05_시작', '서랍의 시작 화면'), ('05_듣는중', '듣는 중'), ('05_막대', '답: 상품 사진이 잘림')]),
 s(6, '운영 도우미', '관리자 (권한만큼)', MADE, place='모든 관리자 화면의 위쪽 [AI 도우미]', kind='오른쪽 패널 400px (1024px 아래는 전체 화면)',
   flow=['[AI 도우미]를 누른다', '예시를 누르거나 묻는다', '표와 요약을 본다', '관련 화면 링크로 가서 직접 처리한다'],
   inp='한국어 질문', out='요약, 표(20줄까지), 처리할 화면 링크, 출처와 읽은 시각', ops=['도우미 고르기', '예시 질문', '보내기·취소', '새 대화'],
   ok=['어느 화면에서나 여는 오른쪽 패널 (IM-1000 A)', '처리는 사람이 기존 화면에서 (AI-5 C)'], mine=['보던 화면을 옆에 둔 채 씀', '처리 단추를 두지 않음'],
   open=['패널이 좁아 표의 날짜와 주문번호가 두 줄로 꺾인다. 넓히기를 둘지', '홈 첫 화면에 "오늘 할 일 요약"을 저절로 보일지 (지금은 물어야 답함)', '답의 표를 엑셀로 받게 할지'],
   img=[('06_시작', '시작'), ('06_도는중', '도는 중'), ('06_답', '답')], test='가짜 모델과 실제 시험 DB로 화면부터 DB까지 이어 봄'),
 s(7, '매일 검증 해설', '배치 조회 권한이 있는 관리자', MADE, place='배치 실행 상세 화면의 "AI 해설" 카드 (끝난 실행만)', kind='업무 화면 안 카드',
   flow=['배치 실행 상세를 연다', '[이 실행 결과를 설명해 주세요]를 누른다', '걸린 규칙과 뜻, 확인할 곳을 본다', '재고 예외 같은 화면으로 가서 확인한다'],
   inp='보고 있는 실행 번호 + 질문', out='결론 한 줄, 규칙별 건수와 뜻, 확인할 곳, 링크', ops=['예시 질문 1개', '이어 묻기'],
   ok=['업무 화면 안 카드 (IM-1000 A)', '관리자가 직접 시작 (AI-86 A)'], mine=['카드가 화면 아래쪽에 있음'],
   open=['위반이 없는 실행에도 카드를 보일지', '배치 목록에서 바로 해설을 볼 수 있게 할지'], img=[('07_답', '답')], test='가짜 모델과 실제 시험 DB로 화면부터 DB까지 이어 봄'),
 s(8, '매출 분석', '매출 통계 권한이 있는 관리자', MADE, place='매출 통계 화면의 "AI 매출 분석" 카드 (고른 기간이 함께 감)', kind='업무 화면 안 카드',
   flow=['매출 통계에서 기간을 고른다', '[이 기간 매출에서 눈에 띄는 점을 알려 주세요]를 누른다', '앞 기간과의 차이와 까닭 후보를 본다'],
   inp='화면의 기간 + 질문', out='요약, 날짜별 비교 표, 출처', ops=['예시 질문 1개', '이어 묻기'],
   ok=['업무 화면 안 카드 (IM-1000 A)', '행동 로그는 다루지 않음 (공통 결정 12)'], mine=['그래프 다음, 표 앞에 둠'],
   open=['답에 그래프를 넣을지 (지금은 표만)', '회원 통계와 상품 통계 화면에도 둘지', '채널 조건을 함께 보낼지 (지금은 기간만)'], img=[('08_답', '답')]),
 s(9, '경영 시뮬레이터', '매출 통계 권한이 있는 관리자', NONE, place='[안] 매출 통계의 새 탭 "시뮬레이터"', kind='[안] 새 쪽 (입력 칸 + 표 + 그래프)',
   flow=['상품과 기준 기간을 고른다', '할인율과 주문량 변화(가정)를 넣는다. 안을 3개까지', '실제 값과 계산 값을 나눠 본다', 'AI의 설명을 읽는다'],
   inp='상품, 기준 기간, 할인율, 주문량 변화', out='실제(판매 수량, 매출, 재고), 가정, 계산(예상 매출, 할인 비용, 차이, 재고 소진일)', ops=['안 더하기', '계산', '이어 묻기'],
   ok=['에이전트를 만든다는 것과 이름 (AI-96 A)'], mine=['계산은 서버가, AI는 설명만', '"예측이 아님"을 늘 보임', '가격 변경 요청으로 이어지는 단추를 두지 않음'],
   open=['숫자를 칸에 넣게 할지, 말로 묻게 할지', '여러 상품이나 분류 전체를 다룰지', '결과를 저장하거나 엑셀로 받을지', '이익은 원가 자료가 없어 계산하지 못한다. 이대로 괜찮은지'], img=[]),
 s(10, '가격 결재', '가격 결재 권한이 있는 관리자', MADE, place='가격 변경 요청 상세의 "AI 검토" 카드 (결재 대기이고 결재 권한이 있을 때만)', kind='업무 화면 안 카드',
   flow=['결재할 요청을 연다', '[결재 전에 확인할 점을 알려 주세요]를 누른다', '바뀌는 가격과 확인할 곳을 본다', '승인과 반려는 기존 단추로 직접 한다'],
   inp='보고 있는 요청 번호 + 질문', out='무엇이 얼마로 언제까지 바뀌는지, 한도 초과 여부, 확인할 곳', ops=['예시 질문 1개', '이어 묻기'],
   ok=['업무 화면 안 카드 (IM-1000 A)', '승인은 사람이 (AI-5 C)'], mine=['승인·반려 단추 아래에 둠', '"승인해도 좋다"는 권고를 하지 않음'],
   open=['승인 단추보다 위에 두어 먼저 읽게 할지', '요청한 사람도 미리 볼 수 있게 할지', '결재함 목록에서 여러 건을 한 번에 정리할지'], img=[('10_답', '답')]),
 s(11, '상품 등록', '상품 쓰기 권한이 있는 MD', MADE, place='스타일 상세의 "AI 상품 설명 초안" 카드 (고칠 수 있는 상태일 때만)', kind='업무 화면 안 카드 → 기존 편집 창',
   flow=['스타일 상세에서 초안을 부탁한다', '칸마다 나온 초안을 읽는다', '[이 칸에 넣기]를 누른다. 적어 둔 글이 있으면 먼저 묻는다', '편집 창에서 고친 뒤 [저장]을 직접 누른다'],
   inp='보고 있는 품번 + 질문', out='칸별 초안(요약 설명, 디자이너 노트, 스타일링 팁, 검색 제목·설명)', ops=['이 칸에 넣기', '바꿔 넣기·그만두기', '편집 창의 저장'],
   ok=['점선 표지, 저장은 사람이 (IM-1003 A)'], mine=['넣을 수 있는 칸은 문구 5개. 고시, 인증, 실측에는 넣지 않음', '한 칸씩 넣음'],
   open=['여러 칸을 한 번에 넣게 할지', '말투(간결하게, 길게)를 고르게 할지', '원래 글과 나란히 견주어 보일지', '스타일을 새로 등록하는 창에서도 쓸지'], img=[('11_답', '초안'), ('11_편집창', '편집 창에 넣은 뒤 (아직 저장 전)')]),
 s(12, '표시·광고 점검', '상품 조회 권한이 있는 관리자', MADE, place='스타일 상세의 "AI 표시·광고 점검" 카드', kind='업무 화면 안 카드',
   flow=['스타일 상세에서 점검을 부탁한다', '확인할 칸, 문구, 까닭을 표로 본다', '필요하면 편집 창에서 직접 고친다'],
   inp='보고 있는 품번 + 질문', out='확인할 곳 표(칸, 문구, 왜 확인하나)', ops=['예시 질문 1개', '이어 묻기'],
   ok=['업무 화면 안 카드 (IM-1000 A)'], mine=['위법인지 판정하지 않음', '고치는 단추를 두지 않음'],
   open=['상품 하나가 아니라 여러 상품을 한 번에 점검할지', '심사 요청 전에 꼭 보게 할지', '찾은 곳에서 그 칸의 편집으로 바로 갈지'], img=[('12_답', '답')]),
 s(13, '운영 회의실', '관리자 (하위 도우미를 하나라도 쓸 수 있는 사람)', NONE, place='[안] 홈의 [AI 도우미] 옆 링크 → 새 쪽', kind='[안] 새 쪽 (참여한 도우미 칸 + 종합 보고서)',
   flow=['볼 일을 적는다', '매출, 운영, 가격 결재, 매일 검증 가운데 필요한 도우미가 나눠 조사한다', '도우미마다 상태와 근거를 본다', '한 보고서로 읽고 먼저 확인할 곳으로 간다'],
   inp='한국어 질문 (1,000자)', out='도우미별 상태와 답, 종합 보고서, 먼저 확인할 것, 빠진 부분', ops=['시작·취소', '근거 펼치기', '업무 화면으로 가기'],
   ok=['협업 대상에 더함 (사용자 지시)', '모델 호출은 재시도까지 12번 (AI-102 A)'], mine=['좁은 패널이 아니라 새 쪽', '토큰과 비용은 AI 사용량 권한이 있는 사람에게만', '하나가 실패해도 보고서는 나옴'],
   open=['어떤 업무에서 쓸지(아침 점검, 주간 보고 등)와 그에 맞는 시작 단추', '참여할 도우미를 사람이 고를지', '보고서를 저장하거나 나눠 볼지'], img=[]),
 s(14, '설계 문서 도우미', '최고 관리자 (개발용)', MADE, place='관리자 왼쪽 메뉴 "운영" 아래 "설계 문서 도우미"', kind='한 쪽 전체 (대화)',
   flow=['메뉴를 연다', '"왜 이렇게 했나"를 묻는다', '답과 결정 번호를 본다'], inp='한국어 질문', out='답, 근거 결정 번호와 제목', ops=['보내기·취소', '출처 펼치기', '새 대화'],
   ok=['처음에는 최고 관리자만 (IM-1004 A)'], mine=['메뉴는 서버의 도우미 목록에 있을 때만 보임'], open=['개발용으로만 둘지, 운영 담당자의 업무 안내로도 쓸지', '출처를 눌러 원문을 볼 수 있게 할지'], img=[('14_답', '답')]),
 s(15, '가상 고객 시험단', '최고 관리자', MADE, place='관리자 "AI 사용량·시험" 메뉴의 "가상 고객 시험" 탭', kind='목록 → 상세 (읽기만)',
   flow=['시험 목록에서 한 회차를 고른다', '고객마다 판정, 단계, 토큰, 비용을 본다', '[보기]로 행동 이력을 펼친다'], inp='없음 (시험은 화면이 아니라 시험 도구가 시작)', out='고객별 결과 표, 단계별 행동과 까닭', ops=['회차 고르기', '행동 이력 보기'],
   ok=['최고 관리자만 (IM-1004 A)', '격리한 시험 DB와 가짜 결제만 (AI-89 A)', '40단계, 10분, 동시 4명 (AI-90 B)'], mine=['시작·중지 단추를 두지 않음', '성공은 고객의 말이 아니라 DB로 판정'],
   open=['화면에서 시험을 시작할 수 있게 할지', '찾은 문제를 할 일로 넘길지', '단계마다 화면 사진을 보일지'], img=[('15_결과', '결과와 행동 이력')]),
 s(16, 'AI 자율 쇼핑 대회', '최고 관리자, 발표를 보는 사람', NONE, place='[안] 가상 고객 시험 상세의 새 탭 "비교"', kind='[안] 네 고객을 나란히 놓은 비교표',
   flow=['네 고객의 목표와 성격을 본다', '결과, 걸린 시간, 단계, 비용을 견준다', '지나간 길과 찾은 화면 문제를 본다'], inp='없음', out='네 고객 비교, 순위, 지나간 길, 찾은 문제', ops=['고객별·비교 탭'],
   ok=['동시 4명까지 (AI-90 B)'], mine=['미리 돌린 결과이면 실행 시각과 모델을 늘 보임', '가짜 모델이면 순위를 매기지 않음'],
   open=['발표에서 결과만 보일지, 도는 모습을 보일지', '순위 기준(지금 안: 성공한 고객끼리 단계가 적은 차례)', '목표가 서로 다른데 순위를 매길지'], img=[]),
]
assert [x['no'] for x in S] == list(range(1, 17))
for x in S:
    for f, _ in x['img']:
        assert (HERE / 'img' / f'{f}.jpg').exists(), f

def level(x):
    return x.get('test') or ('정해 둔 가짜 응답으로 화면만 확인' if x['state'] != NONE else '만든 화면 없음')

def md():
    o = ['# AI 서비스 16개의 화면 자료 (6번 세션)', '', '> **[검토 자료]** ' + NOTE, '', '7번의 검토서(`NN_이름.md`)가 여기의 장을 가리킨다. 사용자에게 묻는 질문은 검토서에만 두고, 이 문서는 화면에서 정할 것을 "미결정"으로 적는다. 같은 내용과 사진을 담은 PDF: `docs/pdf/화면/AI서비스/AI서비스16개_화면_검토자료.pdf`.',
         '이 파일은 `tools/pdfgen/screen/ai_review/gen.py`가 만든다. 직접 고치지 않는다.', '', '**구분:** 사용자 승인 = 사용자가 답한 결정, 6번 판단 = 묻지 않고 정한 것(바꿀 수 있음), 미결정 = 정해야 할 것. `[안]`은 글로만 있는 구성안이다.', '',
         '## 0. 한눈에', '', '| 번호 | 서비스 | 쓰는 사람 | 진입 위치 | 화면 종류 | 지금 |', '|--:|---|---|---|---|---|']
    o += [f"| {x['no']} | {x['nm']} | {x['who']} | {x['place']} | {x['kind']} | {x['state']} |" for x in S]
    o += ['', '### 모두에게 같은 것', '', '| 때 | 화면 |', '|---|---|'] + [f'| {a} | {b} |' for a, b in COMMON]
    o += ['', '**사용자 승인:** ' + '. '.join(COMMON_OK) + '.', '', '**미결정:**', ''] + [f'- {t}' for t in COMMON_OPEN] + ['']
    for x in S:
        o += [f"## {x['no']}. {x['nm']}", '', '| 항목 | 내용 |', '|---|---|', f"| 지금 | {x['state']}. {level(x)} |", f"| 쓰는 사람 | {x['who']} |", f"| 진입 위치 | {x['place']} |", f"| 화면 종류 | {x['kind']} |",
              '| 이용 흐름 | ' + ' → '.join(x['flow']) + ' |', f"| 입력 | {x['inp']} |", f"| 출력 | {x['out']} |", '| 주요 조작 | ' + ', '.join(x['ops']) + ' |', '']
        for t, k in (('사용자 승인', 'ok'), ('6번 판단 (바꿀 수 있음)', 'mine'), ('미결정', 'open')):
            o += [f'**{t}**', ''] + [f'- {v}' for v in x[k]] + ['']
        if x.get('plan'): o += [PLAN_MD, '']
        if x['img']:
            o += ['사진: ' + ', '.join(f"[{c}](../../tools/pdfgen/screen/ai_review/img/{f}.jpg)" for f, c in x['img']), '']
    return '\n'.join(o)

def b(t):
    return re.sub(r'\*\*(.+?)\*\*', r'<b>\1</b>', html.escape(t))
def ul(xs):
    return '<ul>' + ''.join(f'<li>{b(v)}</li>' for v in xs) + '</ul>'
def pic(f, c):
    d = base64.b64encode((HERE / 'img' / f'{f}.jpg').read_bytes()).decode()
    return f'<figure><img src="data:image/jpeg;base64,{d}"><figcaption>{html.escape(c)}</figcaption></figure>'

CSS = '''body{font:12px/1.55 AppleGothic;margin:0 3px 0 1px;color:#222}h1,h2,h3{font-weight:normal;margin:0 0 8px}h1{font-size:24px}h2{font-size:18px;border-bottom:2px solid #222;padding-bottom:4px}h3{font-size:13px;margin-top:10px}
table{border-collapse:collapse;width:100%;table-layout:fixed}th,td{border:1px solid #bbb;padding:4px 7px;vertical-align:top;text-align:left;overflow-wrap:anywhere}th{background:#eef0f4;font-weight:normal}
.sec{break-before:page}.note{border:1px solid #a64b00;padding:8px 12px;margin:8px 0}ul{margin:2px 0;padding-left:16px}.tag{border:1px solid #222;padding:1px 7px;font-size:11px;margin-left:8px}.none{border-style:dashed}
.three td{width:33.3%}
.pl td{border:0;width:35%}.pl td:last-child{width:30%;padding-top:20px}.wf{border:1px solid #888;padding:8px 10px;font-size:10px;line-height:1.45}.wh{font-size:13px;border-bottom:1px solid #aaa;margin-bottom:6px}.wh span,.wr span{float:right;font-size:9px}.wq{background:#eee;padding:4px 7px;margin-bottom:6px}.wa{border:1px dashed #444;padding:6px 8px}.wa p{margin:4px 0}.wl{font-size:9px;color:#555}
.wb{display:inline-block;border:1px solid #888;padding:0 5px;margin:1px 3px 1px 0;font-size:9px}.wb.on{border:2px solid #222}.wb.dk{background:#222;color:#fff}.wc{border-top:1px solid #ccc;padding:5px 0;display:flex}.wi{width:46px;height:57px;background:#ddd;font-size:8px;text-align:center;padding-top:14px;box-sizing:border-box;margin-right:8px;flex:none}.ww{color:#555}.wr{margin:3px 0}.wm{border:1px solid #888;text-align:center;padding:3px}.wk{margin:6px 0 2px}.wx{border:1px solid #888;height:30px}.shots{display:block;break-before:page}figure{display:inline-block;width:48%;margin:0 1% 8px 0;vertical-align:top;break-inside:avoid}figure img{width:100%;border:1px solid #bbb}figcaption{font-size:11px;color:#555}tr{break-inside:avoid}'''

# 상품 찾기의 답: 확정된 결정(AI-103~AI-107)을 담은 구성안. 그림일 뿐 만든 화면이 아니다
PLAN_MD = """**답 화면 구성안 [안]** (확정된 AI-103~AI-107을 담음. 만든 화면이 아님)

```
article.answer "AI answer"
├ ul.conditions "What we looked for"   Women · Coats · Under ₩2,000,000 · Relaxed: wool   ← 서버가 실제로 쓴 조건
├ p  짧은 글
├ div  "4 of 13" · [New in | Price: low to high]                                          ← 움직임은 AI-108
├ ol.compact > li (4개까지, 한 줄에 하나, 높이 약 116px)
│  ├ img 88×110 (눌러서 상세로)
│  ├ Link 상품명 · 색
│  ├ 가격 · 살 수 있는 사이즈 "S M L"
│  ├ p.why "100% wool, belted"
│  └ button "Choose size" → 그 자리에서 사이즈 단추가 펼쳐지고 고르면 "Add to Bag"
├ button "Show 4 more"
└ div.choices  question + button 2~5개 + 직접 쓰는 칸은 늘 아래에
```

지금 카드는 높이 약 480px이라 하나만 보인다. 이 안은 넷이 한 화면(PC 800px)에 거의 들어온다. 휴대폰 390px에서는 둘에서 셋이 보인다."""
def plan_html():
    P = [('MW 1', 'Wool Blend Coat', 'Black', '₩1,690,000', 'S M L', '100% wool, belted'), ('2', 'Double-Breasted Coat', 'Navy', '₩1,790,000', 'M L', 'Wool and cashmere, full length'),
         ('3', 'Cropped Hooded Coat', 'Navy', '₩1,850,000', 'S M', 'Virgin wool, detachable hood'), ('4', 'Oversized Trench', 'Beige', '₩1,950,000', 'S M L', 'Wool lining for winter')]
    card = lambda p, open_: f'<div class="wc"><div class="wi">사진<br>88×110</div><div class="wt"><u>{p[1]}</u> · {p[2]}<br>{p[3]} · {p[4]}<br><span class="ww">{p[5]}</span><br>' + ('<span class="wb">S</span><span class="wb on">M</span><span class="wb">L</span> <span class="wb dk">Add to Bag</span>' if open_ else '<span class="wb">Choose size</span>') + '</div></div>'
    left = '<div class="wf"><div class="wh">Shopping assistant<span>CLOSE</span></div><div class="wq">A black wool coat under ₩2,000,000</div><div class="wa"><div class="wl">AI answer</div><div>① <span class="wb">Women</span><span class="wb">Coats</span><span class="wb">Black</span><span class="wb">Under ₩2,000,000</span></div><p>② Four wool coats within your budget.</p><div class="wr">③ 4 of 13 <span>④ <u>New in</u> · Price: low to high</span></div>' + ''.join(card(p, i == 1) for i, p in enumerate(P)) + '<div class="wm">⑦ Show 4 more</div></div></div>'
    right = '<div class="wf"><div class="wh">Shopping assistant<span>CLOSE</span></div><div class="wq">Something for my mum</div><div class="wa"><div class="wl">AI answer</div><p>Here are two gifts our customers can buy today.</p>' + card(P[0], False) + card(P[3], False) + "<p>⑧ What's your budget?</p><div><span class=\"wb\">Up to ₩300,000</span><span class=\"wb\">Up to ₩1,000,000</span><span class=\"wb\">Over ₩1,000,000</span></div></div><p class=\"wk\">Your question (직접 쓰는 칸은 늘 있음)</p><div class=\"wx\"></div></div>"
    notes = ['① 서버가 실제로 쓴 조건. 푼 조건은 "Relaxed: wool"처럼 따로 (AI-104)', '② 짧은 글', '③ 전체 가운데 몇 개인지 (AI-107)', '④ 정렬 두 가지. 어떻게 움직일지는 AI-108', '⑤ 카드는 한 줄에 하나, 높이 약 116px. 사진과 이름을 누르면 상세로', '⑥ 고른 까닭. 상품 글에 있는 사실만 (AI-107). [Choose size]를 누르면 그 자리에서 사이즈가 펼쳐지고 고른 뒤 담음', '⑦ 이미 본 상품은 빼고 다음 4개', '⑧ 모호할 때: 보일 것이 있으면 먼저 보이고 질문 하나와 단추 2~5개 (AI-106). 하나만 고름']
    return '<div class="sec"><h2>1. 상품 찾기: 답 화면 구성안 <span class="tag none">그림만, 만들지 않음</span></h2><p>확정된 AI-103~AI-107을 담았습니다. 지금 카드는 높이가 약 480px이라 하나만 보이는데, 이 안은 넷을 한 번에 견줄 수 있습니다. 상품과 값은 예시입니다.</p><table class="pl"><tr><td>' + left + '</td><td>' + right + '</td><td>' + ul(notes) + '</td></tr></table></div>'

def page():
    o = [f'<!doctype html><meta charset="utf-8"><style>{CSS}</style><h1>AI 서비스 16개의 화면 검토 자료</h1><p class="note">{b(NOTE)}</p>',
         '<p>각 서비스의 <b>미결정</b> 칸이 정하실 것입니다. 질문과 선택지는 서비스별 설계 검토서에서 따로 드립니다. [안]은 아직 만들지 않은 구성안입니다.</p>',
         ]
    HEAD = ('<table><colgroup><col style="width:5%"><col style="width:17%"><col style="width:17%"><col style="width:32%"><col style="width:17%"><col style="width:13%"></colgroup><tr><th>번호</th><th>서비스</th><th>쓰는 사람</th><th>진입 위치</th><th>화면 종류</th><th>지금</th></tr>')
    line = lambda x: (f"<tr><td>{x['no']}</td><td>{x['nm']}</td><td>{x['who']}</td><td>{html.escape(x['place'])}</td><td>{html.escape(x['kind'])}</td><td>{x['state']}</td></tr>")
    o += ['<h2>고객이 쓰는 서비스 5개</h2>', HEAD, *map(line, S[:5]), '</table><div class="sec"><h2>관리자가 쓰는 서비스 11개</h2>', HEAD, *map(line, S[5:]), '</table></div>']
    o += ['<div class="sec"><h2>모두에게 같은 것</h2><table><colgroup><col style="width:12%"><col></colgroup>'] + [f'<tr><th>{a}</th><td>{html.escape(t)}</td></tr>' for a, t in COMMON]
    o += [f'</table><h3>사용자 승인</h3>{ul(COMMON_OK)}<h3>미결정</h3>{ul(COMMON_OPEN)}</div>']
    for x in S:
        rows = [('쓰는 사람', x['who']), ('진입 위치', x['place']), ('화면 종류', x['kind']), ('이용 흐름', ' → '.join(x['flow'])), ('입력', x['inp']), ('출력', x['out']), ('주요 조작', ', '.join(x['ops'])), ('확인한 정도', level(x))]
        o += [f"<div class=\"sec\"><h2>{x['no']}. {x['nm']}<span class=\"tag{' none' if x['state'] == NONE else ''}\">{x['state']}</span></h2><table><colgroup><col style=\"width:12%\"><col></colgroup>"]
        o += [f'<tr><th>{a}</th><td>{html.escape(t)}</td></tr>' for a, t in rows]
        o += [f"</table><h3>정해진 것과 정할 것</h3><table class=\"three\"><tr><th>사용자 승인</th><th>6번 판단 (바꿀 수 있음)</th><th>미결정</th></tr><tr><td>{ul(x['ok'])}</td><td>{ul(x['mine'])}</td><td>{ul(x['open'])}</td></tr></table>"]
        o += ['<div class="shots">' + ''.join(pic(*i) for i in x['img']) + '</div>' if x['img'] else '<p>사진 없음: 아직 만들지 않은 화면입니다. 자세한 구성안은 <span>docs/AI설계_6번인계_새화면태그트리_2026-12-24.md</span>에 있습니다.</p>', '</div>']
        if x.get('plan'): o.append(plan_html())
    return ''.join(o)

if __name__ == '__main__':
    Path(sys.argv[1]).write_text(page(), 'utf-8')
    (ROOT / 'docs/AI서비스검토/화면자료_6번.md').write_text(md(), 'utf-8')
    print('서비스', len(S), '미결정', sum(len(x['open']) for x in S) + len(COMMON_OPEN))
