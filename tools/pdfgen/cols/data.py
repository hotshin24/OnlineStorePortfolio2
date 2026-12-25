# 회원 도메인 컬럼 정의 (제안, 확정 전)
# 컬럼: (물리명, 한글 논리명, 영문 논리명, 타입, NULL(N=NOT NULL, Y=허용), 기본값, 제약, 설명)
ID = 'BIGINT'
YN = 'CHAR(1)'
TS = 'DATETIME(6)'
def yn(p, ko, en, d, desc):
    return (p, ko, en, YN, 'N', f"'{d}'", 'CK (Y/N)', desc)

T = []  # (테이블, 한글, 영문, 설명, 근거, PK 방식, CACHE, 삭제 방식, 파티션, 보유, 논리삭제, PII, 컬럼, 인덱스·제약, 확인)

# ---------------------------------------------------------------- 1 MBR_GRADE
T.append(dict(
 t='MBR_GRADE', ko='회원 등급 기준 및 등급 혜택 (적용 기간별 버전)', en='Member Grade Criteria and Benefits (Versioned by Application Period)',
 desc=('등급별 산정 기준(최근 12개월 구매 확정 금액)과 혜택을 담는 마스터. 기준이 바뀌면 같은 등급 코드로 새 행을 추가해 적용 기간으로 버전을 관리한다. '
      '등급은 5단계(웰컴, 실버, 골드, 플래티넘, 블랙)이고 초기 데이터 5행은 표 아래에 있다 (C-158 A, C-163 A). '
      '새 버전의 시작일 0시에 배치가 같은 등급 코드의 회원을 새 버전으로 옮긴다 (C-164 A, 회원 `GRADE_ID` 설명). 1차에는 등급 기준 관리와 자동 등급 배치가 없어 새 버전을 넣는 Flyway 파일이 같은 파일에서 회원을 옮기고, 배치는 2차다 (C-306 B).'),
 basis='14, 35-1, 35-2, 35-6, C-158~C-164', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='논리 삭제 (마스터). 자식(회원, 등급 이력)이 있으면 삭제 불가, `USE_YN`으로 중지', part='없음', keep='-', ldel=True, pii=False,
 cols=[
 ('GRADE_ID','등급 기준 ID','Member Grade Version Unique Identifier',ID,'N','','PK','등급 기준 한 버전(등급 코드 × 적용 기간)을 식별하는 대리 키. 회원 테이블과 등급 이력이 이 값을 FK로 참조한다.'),
 ('GRADE_CD','회원 등급 코드','Member Grade Code','VARCHAR(30)','N','','UK1','같은 등급의 여러 버전이 공유하는 코드. `WELCOME`, `SILVER`, `GOLD`, `PLATINUM`, `BLACK` 5개 (C-158 A). 값은 이 테이블의 행이고(35-1), 같은 값을 공통코드 `MEMBER_GRADE` 그룹에도 둔다. 등급 행을 더하거나 바꾸면 애플리케이션이 공통코드 행을 같은 트랜잭션에서 고치고, 매일 검증 배치가 두 곳을 대조한다. CK는 없다 (C-224 재확인 A). 초기 5행은 아래 값 행과 표 아래 초기 데이터 표 (C-221 A).'),
 ('GRADE_NM','등급명','Member Grade Display Name','VARCHAR(34)','N','','','고객 화면과 안내 메시지에 보이는 등급 이름. 예: 골드.'),
 ('GRADE_ORDER_SN','등급 서열','Member Grade Rank Order Sequence Number','INT','N','','CK (>= 1)','등급 비교와 승급 판정에 쓰는 순서. 값이 클수록 상위 등급. 강등이 없으므로(35-3) 승급 판정 때 현재 등급보다 큰 값만 적용한다. 가입할 때 넣는 첫 등급은 가입일에 적용 중이고(시작 일자 ≤ 가입일, 종료 일자가 NULL이거나 가입일 이후) 사용 중(`USE_YN = Y`)인 버전 중 이 값이 가장 작은 행이다 (C-102 A).'),
 ('EVALUATION_PERIOD_MONTH_CNT','등급 산정 기간(개월)','Grade Evaluation Period Month Count','INT','N','12','CK (1~60)','최근 몇 개월의 구매 확정 금액으로 산정할지. 결정 14-3에 따라 12.'),
 ('MIN_PURCHASE_CONFIRMED_AMT','등급 달성 최소 구매 확정 금액','Minimum Purchase Confirmed Amount for Grade (KRW)','DECIMAL(15,0)','N','0','CK (>= 0)','산정 기간 동안 이 금액 이상을 구매 확정하면 이 등급이 된다. 반품·취소 금액은 제외 (14-2).'),
 ('APPLY_START_DT','등급 기준 적용 시작일','Grade Criteria Application Start Date','DATE','N','','UK1','이 버전이 적용되기 시작하는 날. 이날 0시 배치가 같은 등급 코드의 옛 버전을 가리키는 회원을 이 버전으로 옮긴다 (C-164 A, 배치는 2차, 1차에는 새 버전을 넣는 Flyway 파일이 함께 옮김, C-306 B). 시각 부분은 0. `= DATE(…)` CHECK는 걸지 않고 날짜만 받는 것은 애플리케이션 공통 변환이 맡는다 (다른 도메인과 같음, C-103 B).'),
 ('APPLY_END_DT','등급 기준 적용 종료일','Grade Criteria Application End Date','DATE','Y','','CK (>= 시작 일자)','이 버전의 마지막 적용일. NULL이면 현재 적용 중이고 CHECK는 통과한다. 같은 등급 코드에서 기간이 겹치지 않는지는 애플리케이션이 검증 (35-2). 같은 날 적용 중인 사용 중 버전끼리 서열(`GRADE_ORDER_SN`)이 겹치지 않는지도 등록할 때 함께 검증한다. 첫 등급이 하나로 정해지게 하려는 것이다 (C-102 A). 시각 부분은 0 (C-103 B).'),
 ('DISCOUNT_RT','등급 할인율','Grade Product Discount Rate (Percent)','DECIMAL(5,2)','N','0','CK (0~100)','이 등급 회원에게 주는 상품 할인율. 예: 5.00 = 5%.'),
 ('POINT_EARN_RT','등급 적립률','Grade Point Accumulation Rate (Percent)','DECIMAL(5,2)','N','0','CK (0~100)','구매 확정 금액 대비 적립률.'),
 yn('FREE_DELIVERY_YN','기본 배송비 면제 여부','Grade Free Shipping Benefit Flag','N','Y면 이 등급 회원의 기본 배송비를 받지 않는다.'),
 ('BIRTHDAY_COUPON_DISCOUNT_POLICY_ID','생일 쿠폰 할인 정책 ID','Grade Birthday Coupon Discount Policy Identifier',ID,'Y','','FK → `PRM_DISCOUNT_POLICY` (후보)','생일에 발급할 쿠폰 정책. NULL이면 생일 쿠폰 없음. 대상 추출은 회원 생일 월일 컬럼 사용 (25-2). "(후보)"는 대상 테이블 이름이 후보라는 뜻이다. 가리키는 테이블은 프로모션 설계(PM-1~PM-41)로 정해졌고, 프로모션 테이블 이름이 확정되면 표시를 지운다 (C-272 A).'),
 ('GRADE_COUPON_PACK_ID','월간 등급 쿠폰팩 ID','Grade Monthly Coupon Pack Identifier',ID,'Y','','FK → `PRM_COUPON_PACK` (후보)',
  '등급 산정 뒤 매월 1일에 발급할 쿠폰 묶음. 구성(쿠폰 정책 × 장수)은 프로모션 도메인이 관리하고 매월 바꿀 수 있다. NULL이면 쿠폰팩 없음. '
  '결정 때 이름은 `GRADE_COUPON_POLICY_ID`(쿠폰 정책 하나)였다 (C-160 A, 35-6 변경). "(후보)"는 대상 테이블 이름이 후보라는 뜻이다(프로모션 PM-11 B로 테이블은 정해짐, 이름 확정 때 지움, C-272 A).'),
 ('MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT','월 무료 교환·반품 허용 횟수','Monthly Free Return and Exchange Count','INT','Y','0','CK (>= 0)',
  '배송비 없이 교환·반품할 수 있는 달력 월 기준 횟수. 0이면 없음, NULL이면 무제한이다(CHECK는 NULL을 통과시킴). '
  '사용 횟수 집계와 한도 검사는 클레임 도메인 (C-161 A). '
  '신청 당시 등급 기준, 고객 귀책 단순 변심·사이즈만, 철회·거절이면 되돌림, 신청 회원 행 잠금 뒤 셈 (클레임 CL-34 A·CL-37 A, C-269 A).'),
 yn('EARLY_ACCESS_YN','신상품 선구매·응모 우선 여부','New Product Early Access Flag','N','Y면 신상품 선구매와 한정판 응모 우선권을 준다. 적용 규칙은 상품·프로모션 도메인 (C-162 A).'),
 yn('USE_YN','등급 사용 여부','Grade In-Use Flag','Y','N이면 새 산정에 쓰지 않는다. 삭제와 따로 관리 (선행 결정 4).'),
 ('GRADE_DESC','등급 기준·혜택 설명','Grade Criteria and Benefit Description','VARCHAR(334)','Y','','','관리자용 설명과 고객 안내 문구.'),
 ],
 idx=['UK `UK_MBR_GRADE_GRADE_CD_APPLY_START_DT` (GRADE_CD, APPLY_START_DT)', 'IX `IX_MBR_GRADE_GRADE_CD` (GRADE_CD, APPLY_END_DT)',
      'IX `IX_MBR_GRADE_BIRTHDAY_COUPON_DISCOUNT_POLICY_ID` (`BIRTHDAY_COUPON_DISCOUNT_POLICY_ID`, FK 인덱스, C-246 A)', 'IX `IX_MBR_GRADE_GRADE_COUPON_PACK_ID` (`GRADE_COUPON_PACK_ID`, FK 인덱스, C-246 A)'],
 check=[],
))

# ---------------------------------------------------------------- 2 MBR_TAG
T.append(dict(
 t='MBR_TAG', ko='회원 마케팅 분류 태그 마스터', en='Member Marketing Classification Tag Master',
 desc='마케팅 분류용 태그 목록. 관리자 화면에서 운영 중에 만들고 수정한다 (11-5 B). 혜택이 걸린 유형은 회원 유형 코드로 따로 관리한다.',
 basis='11-1 보충 B, 11-5 B', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='논리 삭제 (마스터). 회원 매핑이 있으면 삭제 불가, `USE_YN`으로 중지', part='없음', keep='-', ldel=True, pii=False,
 cols=[
 ('TAG_ID','회원 태그 고유 식별 번호','Member Tag Unique Identifier',ID,'N','','PK','태그를 식별하는 대리 키.'),
 ('TAG_CD','회원 태그 업무 코드','Member Tag Business Code','VARCHAR(50)','N','','UK','태그를 구분하는 영문 코드. 재사용 금지 값 (선행 결정 4). 값은 이 테이블의 행이고 운영 중 관리자가 더한다 (11-5 B). 같은 값을 공통코드 `MEMBER_TAG` 그룹에도 두고, 태그 행을 더하거나 바꾸면 애플리케이션이 공통코드 행을 같은 트랜잭션에서 고치며, 매일 검증 배치가 두 곳을 대조한다. CK는 없다 (C-224 재확인 A). 오픈 때 넣는 초기 8행은 아래 값 행과 표 아래 초기 데이터 표 (C-222 B, C-223 A).'),
 ('TAG_NM','회원 태그 이름','Member Tag Name','VARCHAR(34)','N','','','관리자 화면에 보이는 이름.'),
 ('TAG_DESC','회원 태그 용도 설명','Member Tag Purpose Description','VARCHAR(167)','Y','','','태그를 붙이는 기준과 쓰는 곳.'),
 yn('USE_YN','태그 사용 여부','Tag In-Use Flag','Y','N이면 새로 붙일 수 없다.'),
 ],
 idx=['UK `UK_MBR_TAG_TAG_CD` (TAG_CD)'], check=[],
))

# ---------------------------------------------------------------- 3 MBR_MEMBER
M = []
M += [
 ('MEMBER_ID','회원 ID','Member Unique Identifier',ID,'N','','PK','회원을 식별하는 대리 키. 가입 INSERT 직후 같은 트랜잭션에서 `LAST_INSERT_ID()`로 받은 본인 ID를 생성자 컬럼에 기록한다 (선행 결정 8, MY-1 A). [확정 2026-11-22]'),
 ('MEMBER_NO','회원번호','Public Member Number for Customer Display','VARCHAR(11)','N','','UK, CK (`M` + 숫자 10자리)','고객센터·영수증·URL에 쓰는 번호. `M` + 랜덤 숫자 10자리. UK 충돌 시 다시 생성 (5-2). 탈퇴 후에도 남는 재사용 금지 값 (28-1). URL에 쓸 때는 로그인한 본인의 번호인지 반드시 검사한다. 번호를 추측하기 어렵다는 것만으로는 접근 통제가 되지 않는다 (안전성 확보조치 기준 6조 3항, 법률 L7-3). [확정 2026-11-22]'),
 ('ANALYTICS_IDENTIFIER_VAL','외부 분석용 회원 식별 값','Random Member Identifier Value for External Analytics','VARCHAR(36)','Y','','UK, CK (테이블 수준)','외부 분석 도구에 보내는 무작위 값 (UUID). 내부 PK를 노출하지 않으려고 둔다 (선행 결정 12-4). 탈퇴 후 NULL (법률 L1-1, 28-6 변경). 그래서 NULL 허용. NULL로 바꾸는 때는 탈퇴 확정이 아니라 외부 분석 데이터 삭제가 끝난 때(삭제 상태 `CONFIRMED`)나 외부로 보낸 적이 없다고 판정한 때(`NOT_TRANSFERRED`)다. 삭제 요청이 실패해도 재시도할 수 있게 하려는 것이다 (C-135 A, 28-6 변경). `PENDING`·`REQUESTED`·`FAILED`이면 NOT NULL(재시도·수동 처리에 필요). 최종 실패는 운영자가 수동 처리를 마치면 상태를 `CONFIRMED`로 바꾸고 완료 확인 일시를 기록하며 이 값을 NULL로 바꾼다. 그래서 `FAILED`로 남은 행이 미처리 목록이다 (C-141 A). 행동 분석 국외 이전에 동의하지 않은 회원도 값은 만들되 외부로 보내지 않는다 (법률 L7-1). (확정 표시는 C-135 A로 내용이 바뀌어 비웠다, C-123 A와 같은 규칙)'),
 ('ANALYTICS_DATA_DELETION_STATUS_CD','외부 분석 데이터 삭제 상태 코드','External Analytics Data Deletion Status Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','외부 전송 없음 / 요청 대기 / 요청함 / 완료 / 최종 실패. 탈퇴 확정 때 채운다(탈퇴이면 NOT NULL, 탈퇴가 아니면 NULL). 국외 이전 동의 이력이 한 번도 없으면 `NOT_TRANSFERRED`, 있으면 `PENDING`으로 시작해 삭제 API 호출에 성공하면 `REQUESTED`, 업체 쪽 삭제 완료를 확인하면 `CONFIRMED`. 시도 한도를 넘기면 `FAILED`로 두고 운영자에게 알린다. 운영자가 수동 처리를 마치면 `CONFIRMED`로 바꾼다 (C-135 A, C-141 A, 법률 L1-3, L7-2). 탈퇴가 아니면 NULL(탈퇴 유예·병합 포함, DB CHECK, C-141 A).'),
 ('ANALYTICS_DATA_DELETION_ATTEMPT_CNT','외부 분석 데이터 삭제 시도 횟수','External Analytics Data Deletion Attempt Count','INT','N','0','CK (테이블 수준)','삭제 API 호출 시도 횟수 (성공·실패 모두). 삭제 상태가 NULL이거나 `NOT_TRANSFERRED`이면 0 (C-141 A). 한도는 정책값 `ANALYTICS_DATA_DELETION_MAX_ATTEMPT`(3회, 소셜 토큰 폐기 C-54와 같음). 재시도 간격은 배치 도메인에서 정한다 (C-135 A).'),
 ('ANALYTICS_DATA_DELETION_REQUESTED_AT','외부 분석 데이터 삭제 요청 일시','External Analytics Data Deletion Requested At',TS,'Y','','CK (테이블 수준)','삭제 API 호출에 성공한 시각. 처리 증빙이라 탈퇴 후에도 남긴다 (법률 L1-3). `REQUESTED`이면 NOT NULL, 삭제 상태가 NULL이거나 `NOT_TRANSFERRED`이면 NULL. `CONFIRMED`는 수동 완료일 수 있어 필수가 아니다 (C-141 A).'),
 ('ANALYTICS_DATA_DELETION_VERIFIED_AT','외부 분석 데이터 삭제 확인 일시','External Analytics Data Deletion Confirmed At',TS,'Y','','','외부 도구에서 삭제가 끝난 것을 배치가 확인한 시각. 파기 증빙이라 탈퇴 후에도 남긴다. 맞춤형 광고 플랫폼의 요청·완료 컬럼(18-7, 18-8)과 같은 방식 (법률 L7-2, 개인정보 보호법 21조·26조 4항). 삭제 상태가 `CONFIRMED`이면 NOT NULL (C-135 A). 그 밖의 상태와 NULL이면 NULL, 요청 일시보다 앞설 수 없다 (C-141 A).'),
 ('MEMBER_STATUS_CD','회원 상태 코드','Member Account Status Code','VARCHAR(30)','N',"'ACTIVE'",'CK (값 목록)','회원 상태. 허용 전이는 애플리케이션이 관리하고 DB는 값만 제한 (10-1, 10-3). 바뀔 때마다 `SYS_STATUS_HIST`에 기록. 전체 정지 중 휴면 조건이 되면 휴면 우선: `DORMANT`로 바꾸고, 휴면 해제 때 유효한 전체 정지 행이 있으면 `ACTIVE`가 아니라 `SUSPENDED`로 되돌린다 [확정 2026-11-22].'),
 ('MEMBER_STATUS_CHANGED_AT','회원 상태 변경 일시','Member Account Status Last Changed At',TS,'N','CURRENT_TIMESTAMP(6)','','상태가 마지막으로 바뀐 시각. 휴면 전환·탈퇴 유예 계산과 화면 표시에 쓴다. [확정 2026-11-22: 제안 수용]'),
 ('JOINED_AT','회원 가입 완료 일시','Member Joined At',TS,'N','','','본인인증까지 마쳐 가입이 완료된 시각 (4-2). 시스템 컬럼 `CREATED_AT`과 분리한 업무 일시라 데이터 이관 때도 값을 유지한다. 가입 기간 통계, 가입 쿠폰, 등급 산정에 쓴다. [확정 2026-11-22]'),
 yn('TEST_ACCOUNT_YN','테스트·내부 운영 계정 여부','Test or Internal Operation Account Flag','N','QA·모니터링·앱 심사용 계정이면 Y. 관리자가 지정한다. Y인 회원은 가입·매출 통계, 등급 산정, 쿠폰 자동 발급, 외부 분석 도구·맞춤형 광고 플랫폼 전송에서 뺀다. 혜택 유형(`MEMBER_TYPE_CD`)과 섞지 않으려고 따로 둔다 (C-23).'),
]
M += [
 ('MEMBER_NM','회원 실명','Member Legal Name','VARCHAR(50)','Y','','IX, CK (테이블 수준)','본인인증으로 받은 실명. 평문이다 (암호화 범위 변경 C-72, 이름 C-80). 정상·정지·탈퇴 유예 회원은 NOT NULL (C-101 A). 활동 회원의 이름 부분 검색에 단독 IX를 쓴다 (C-77). 휴면 중에는 `SYS_PII_ARCHIVE`로 옮기고 NULL (27-3). 휴면 회원은 조합 해시로 검색한다. 탈퇴 시 NULL. 개명해 재인증하면 새 이름으로 바꾼다. 평문이어도 변경 사실만 `SYS_DATA_CHANGE_LOG`에 남기고 이전 이름은 남기지 않는다 (C-16). 환불 계좌 인증은 재인증 필요로 바뀐다 (C-17). [확정 2026-11-23]'),
 ('EMAIL_ENC','이메일 암호문','Member Email Address Ciphertext','VARBINARY(283)','Y','','','로그인 ID 겸 연락 수단 (2번). 평문 최대 254바이트. 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 이메일을 바꿀 때 새 주소는 `SYS_VERIFICATION_CODE`에서 인증이 끝난 뒤 교체한다 (C-8). [확정 2026-11-22]'),
 ('EMAIL_HASH','이메일 검색용 해시','Member Email Address Search Hash','BINARY(32)','Y','','UK','소문자·공백 제거로 정규화한 이메일의 HMAC-SHA256. 로그인과 중복 검사에 쓴다. 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 탈퇴 회원에게 이 값이 남지 않는 것은 상세 행이 없는 것으로 지키고, 애플리케이션 처리와 매일 검증 배치가 맡는다 (선행 결정 4, C-190 A). 이메일 변경 인증이 끝나 교체할 때 다시 계산한다 (C-8). [확정 2026-11-22]'),
 ('MOBILE_PHONE_NUMBER_ENC','휴대폰 번호 암호문','Member Mobile Phone Number Ciphertext','VARBINARY(49)','Y','','','본인인증으로 받은 휴대폰 번호. 숫자만 저장 (평문 최대 20바이트). 휴면 중 이동, 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 번호를 바꿔 재인증하면 새 번호로 바꾼다. 같은 번호를 가진 다른 회원이 있으면 본인인증한 쪽이 우선이고, 그 회원의 휴대폰 값 4개(이 컬럼, 해시, 통신사, 실명·뒤 4자리 해시)를 NULL로 바꾼다 (C-15). 그 회원이 휴면 중이면 `SYS_PII_ARCHIVE`에 옮겨 둔 휴대폰 번호도 함께 NULL로 바꾼다 (C-19). [확정 2026-11-22]'),
 ('MOBILE_PHONE_NUMBER_HASH','휴대폰 번호 검색용 해시','Member Mobile Phone Number Search Hash','BINARY(32)','Y','','UK','숫자만 남긴 휴대폰 번호의 HMAC-SHA256. 비회원 주문 연결(14-6)과 중복 검사에 쓴다. 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 탈퇴 회원에게 이 값이 남지 않는 것은 상세 행이 없는 것으로 지키고, 애플리케이션 처리와 매일 검증 배치가 맡는다 (C-190 A). 번호 재할당으로 UK가 겹치면 C-15에 따라 이전 보유 회원 쪽을 NULL로 바꾼다. 정상 회원인데 이 값이 NULL이면 다음 로그인 때 휴대폰 본인인증을 요구한다 (C-15). 번호를 바꿔 재인증하면 다시 계산한다 (C-14). [확정 2026-11-22]'),
 ('MOBILE_CARRIER_CD','휴대폰 통신사 코드','Mobile Carrier Code','VARCHAR(20)','Y','','','본인인증 결과의 통신사. 값은 `SYS_CODE`(통신사 그룹, 알뜰폰 구분 포함). 업체 결과 값과 다르면 애플리케이션이 매핑한다. 휴대폰 번호를 바꿔 재인증하면 갱신. 탈퇴 확정 때 상세 행째 지운다 (C-189 B). [확정 2026-11-22]'),
 ('BIRTH_DT','회원 생년월일','Member Birth Date','DATE','Y','','CK (테이블 수준)','본인인증 결과. 평문 `DATE`다 (C-72, C-75). 정상·정지·탈퇴 유예·휴면 회원은 NOT NULL이라 미성년 주문 차단(1차-7 A)이 빈 값으로 통과하지 않는다 (C-101 A). 탈퇴 시 NULL. 재인증 결과의 생년월일이 다르면(정정 등) 새 값으로 바꾸고, 실명·생년월일 조합 해시, 생일 월일, 가입 당시 연령대를 함께 다시 계산한다 (C-18). 생일 월일 파생 컬럼은 평문화 뒤에도 그대로 둔다 (C-79). 연령대는 가입 유입 경로 테이블의 가입 당시 값만 두고, 현재 연령대는 이 컬럼으로 계산한다 (C-81). [확정 2026-11-23]'),
 ('MEMBER_NAME_BIRTH_DATE_HASH','이름·생년월일 검색용 해시','Member Legal Name and Birth Date Search Hash','BINARY(32)','Y','','IX','관리자 회원 검색용. 공백을 없앤 실명 + `YYYYMMDD` 생년월일을 합쳐 HMAC-SHA256. 정확히 일치할 때만 검색된다. 생일이 같은 동명이인이 있을 수 있어 UK는 걸지 않는다. 휴면 중에도 그대로 두어 휴면 회원도 검색된다 (이름 원문만 분리 보관). 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 개명이나 생년월일 정정으로 재인증하면 다시 계산한다 (C-14, C-18). [확정 2026-11-22]'),
 ('MEMBER_NAME_MOBILE_PHONE_NUMBER_LAST_FOUR_DIGITS_HASH','이름·휴대폰 끝 4자리 검색용 해시','Member Legal Name and Mobile Phone Last Four Digits Search Hash','BINARY(32)','Y','','IX','고객센터의 "이름 + 휴대폰 뒤 4자리" 검색용. 공백을 없앤 실명 + 휴대폰 번호 뒤 4자리를 합쳐 HMAC-SHA256. 뒤 4자리만으로는 값이 1만 개뿐이라 실명과 조합해서만 둔다. 동명이인이 같은 뒤 4자리를 쓸 수 있어 UK는 걸지 않는다. 개명이나 휴대폰 번호를 바꿔 재인증하면 다시 계산한다. 휴면 중에도 그대로 두고(실명·생년월일 조합 해시와 같음), 탈퇴 확정 때 상세 행째 지운다 (C-189 B) (컬럼 검토 C-12).'),
 ('BIRTH_MONTH_DAY_VAL','생일(월·일)','Birth Month and Day for Birthday Coupon (Plaintext)','VARCHAR(4)','Y','','CK (`MMDD` 형식)','생일 쿠폰 대상을 SQL로 뽑으려고 평문으로 둔 월일 (25-2 D). 생년월일이 평문이 된 뒤에도 일반 인덱스로 쓰려고 유지한다 (C-79). 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 재인증으로 생년월일이 바뀌면 다시 계산한다. 이미 발급한 생일 쿠폰은 그대로 둔다 (C-18). [확정 2026-11-22]'),
 ('GENDER_CD','회원 성별 코드','Member Gender Code','VARCHAR(10)','Y','','CK (값 목록)','본인인증 결과의 성별 (37-4 A). 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 재인증 결과가 다르면(정정) 새 값으로 바꾸고 변경 사실만 기록한다 (C-18). [확정 2026-11-22]'),
 ('FOREIGNER_YN','외국인 여부','Foreigner Flag','CHAR(1)','Y','','CK (Y/N)','본인인증 결과의 내외국인 구분. Y = 외국인. 파기 대상이라 NULL 허용 (선행 결정 7). 탈퇴 확정 때 상세 행째 지운다 (C-189 B). 재인증 결과가 다르면(귀화 등) 새 값으로 바꾸고 변경 사실만 기록한다 (C-18). [확정 2026-11-22]'),
 ('CI_HASH','본인인증 CI 해시','Identity Verification Connecting Information Hash','BINARY(32)','Y','','UK, CK (테이블 수준)','본인인증 CI의 HMAC-SHA256. 1인 1계정 보장 (4-1). 원문은 저장하지 않음 (4-3). CI 전용 HMAC 키를 쓰고 교체하지 않는다. 키가 유출되면 재인증으로 다시 받는다 (C-25). 정상·정지·탈퇴 유예·휴면 회원은 NOT NULL (C-101 A). 탈퇴 유예 중에는 철회할 수 있어 그대로 둔다. 탈퇴 확정 때 값을 `REJOIN_CHECK_CI_HASH`로 옮기고 NULL로 바꿔, 같은 사람이 일반 UK에 막히지 않고 바로 재가입할 수 있게 한다 (39-1, 28-2 변경, C-100 C). 병합으로 흡수된 계정도 병합 때 NULL로 바꾼다 (C-100 C). 휴대폰 번호 변경·개명 재인증(`UPDATE_IDENTITY_INFO`) 때 인증 결과의 CI 해시가 이 값과 같아야 갱신한다 (C-14).'),
 ('DEFAULT_DELIVERY_ADDRESS_ID','기본 배송지 ID','Default Delivery Address Identifier',ID,'Y','','FK → `MBR_DELIVERY_ADDRESS` (복합 FK: 기본 배송지 ID + 회원 ID)','회원의 기본 배송지. 배송지 데이터는 `MBR_DELIVERY_ADDRESS`에만 있고 여기는 가리키기만 한다. 기본 배송지의 기준은 이 컬럼 하나다 (21-2 변경, C-47). (기본 배송지 ID, `MEMBER_ID`)로 배송지의 (배송지 ID, 회원 ID) UK를 참조해 다른 회원의 배송지는 DB가 막는다. 배송지가 없으면 NULL이고 NULL이면 FK 검사를 하지 않는다. ON DELETE SET NULL은 `MEMBER_ID`까지 NULL로 바꾸려다 실패하므로 걸지 않는다. 첫 배송지를 등록하면 자동으로 그 배송지를 가리킨다. 회원이 기본 배송지를 지우면 애플리케이션이 먼저 이 값을 남은 배송지 중 최근 사용 일시가 가장 늦은 것(사용 기록이 없으면 최근 등록한 것)으로 바꾸고, 남은 배송지가 없으면 NULL로 바꾼 뒤 지운다 (C-58 A). 탈퇴 확정 때는 상세 행을 지운 뒤 배송지를 모두 물리 삭제한다 (28-4, C-189 B). 휴면 전환 때는 이 값을 `SYS_PII_ARCHIVE`에 적고 NULL로 바꾸며, 해제 때 되돌린다 (C-62).'),
 ('NICKNAME_NM','회원 닉네임','Member Nickname','VARCHAR(20)','Y','','UK','리뷰·Q&A에 평문으로 보이는 이름 (37-2 B). 탈퇴 확정 때 상세 행째 지워져 다른 회원이 바로 쓸 수 있다 (39-6, C-189 B). 변경 횟수는 제한하지 않고, 바꾸면 이전·이후 값을 `SYS_DATA_CHANGE_LOG`에 기록한다 (C-26). [확정 2026-11-22]'),
 ('HASH_KEY_VER','검색용 해시 키 버전','Search Hash HMAC Key Version','VARCHAR(10)','N',"'1'",'','이메일·휴대폰 해시와 조합 해시 2개(실명·생년월일, 실명·휴대폰 뒤 4자리)를 계산한 HMAC 키 버전. 키를 바꾸면 배치가 행마다 암호문(휴면 회원은 `SYS_PII_ARCHIVE` 원문)을 복호화해 새 키로 다시 계산하고 이 값을 바꾼다. 교체 기간에는 로그인·중복 검사·관리자 검색을 두 키로 계산한 값으로 모두 조회한다. `CI_HASH`는 원문이 없어 다시 계산할 수 없으므로 대상이 아니다 (C-25). `EMPLOYEE_COMPANY_EMAIL_HASH`도 같은 이유로 대상이 아니고 재인증 때 새 키로 바뀐다 (C-39). 탈퇴 확정 때 해시와 함께 상세 행째 지운다 (C-189 B, C-185 A 보완: 탈퇴 뒤 남기기로 한 7개 중 이 값만 빠짐).'),
]
M += [
 ('EMAIL_VERIFIED_YN','이메일 인증 여부','Email Ownership Verified Flag',YN,'N',"'N'",'CK (Y/N), CK (테이블 수준)','이메일 인증 링크를 확인했는지 (30-7). Y이면 `EMAIL_VERIFIED_AT`이 있어야 한다. 이메일을 바꿀 때는 인증을 마친 새 주소만 들어오므로(C-8) Y로 두고 인증 일시를 새로 기록한다 (C-29). 소셜 가입은 제공자가 응답에 이메일 인증 여부를 주면 그 값을 따르고(Y이면 인증 일시 = 가입 시각), 주지 않으면 N이다 (C-31). 탈퇴 확정 때 상세 행째 지운다 (C-189 B) (28-1, C-32). [확정 2026-11-23]'),
 ('EMAIL_VERIFIED_AT','이메일 인증 일시','Email Ownership Verified At',TS,'Y','','','이메일 인증을 마친 시각. 이메일을 바꾸면 새 주소의 인증 완료 시각으로 바꾼다 (C-8, C-29). 탈퇴 확정 때 상세 행째 지운다 (C-189 B) (28-1, C-32). [확정 2026-11-23]'),
 ('LAST_IDENTITY_VERIFIED_AT','최근 본인인증 완료 일시','Last Identity Verification Completed At',TS,'Y','','','가입·복구·잠금 해제 등에서 마지막으로 본인인증한 시각 (30-7). 탈퇴 확정 때 상세 행째 지운다 (C-189 B) (28-1, C-32). [확정 2026-11-23]'),
 yn('IDENTITY_REVERIFICATION_REQUIRED_YN','본인 재인증 필요 여부','Identity Reverification Required Flag','N','Y이면 다음 로그인 때 휴대폰 본인인증을 요구하고, 인증을 마치면 N으로 되돌린다. 번호 재할당으로 휴대폰 값을 잃은 이전 보유 회원(C-15)에게 Y로 바꾼다. 사유는 `SYS_DATA_CHANGE_LOG` 기록으로 확인한다 (C-27). 탈퇴 확정 때 상세 행째 지운다 (C-189 B) (28-1, C-32). [확정 2026-11-23]'),
 ('LAST_ACTIVITY_AT','최근 서비스 이용 일시','Last Service Activity At',TS,'Y','CURRENT_TIMESTAMP(6)','','로그인과 로그인 유지 토큰 재발급(7-3) 때 갱신한다. 같은 날 이미 갱신했으면 UPDATE를 생략해 하루 1회만 쓴다. 가입 때 가입 시각으로 채운다. 휴면 판정(27-2, 1년)과 휴면 사전 안내(27-4)의 기준이다. 자동 로그인으로 계속 쓰는 회원이 휴면으로 바뀌지 않게 둔다 (C-30). 휴면 회원의 로그인은 이 값을 갱신하지 않고, 휴면 해제 때 상태·해제 일시와 한 UPDATE로 바꾼다(휴면이면 안내 일시 ≥ 이 값 CHECK, C-145 A). 탈퇴 확정 시 NULL (28-1, C-32). 그래서 NULL 허용. [확정 2026-11-23]'),
 ('LAST_LOGIN_AT','최근 로그인 일시','Last Login At (All Login Methods)',TS,'Y','','','어떤 수단으로든 실제로 로그인하면 갱신 (8-2 C). 토큰 재발급으로는 바뀌지 않는다. 휴면 판정은 `LAST_ACTIVITY_AT`으로 한다 (C-30). 탈퇴 확정 때 상세 행째 지운다 (C-189 B) (28-1, C-32). [확정 2026-11-23]'),
 ('LAST_LOGIN_CHANNEL_CD','최근 로그인 판매 채널 코드','Last Login Sales Channel Code','VARCHAR(20)','Y','','CK (PC/MOBILE_WEB/APP)','최근 로그인 채널 (선행 결정 10-1). 탈퇴 확정 때 상세 행째 지운다 (C-189 B) (28-1, C-32). [확정 2026-11-23]'),
]
M += [
 ('MEMBER_TYPE_CD','회원 혜택 유형 코드','Member Benefit Type Code','VARCHAR(30)','N',"'GENERAL'",'CK (값 목록)','혜택이 걸린 회원 유형 (11-1 보충 B, 11-3). 마케팅 분류는 태그로 따로 관리. `VIP_MANUAL`은 등급과 다른 혜택 체계를 받는 별도 회원군(셀럽, 주요 거래처 등)에 쓴다. 같은 등급 체계 안에서 일시적으로 올려 줄 때(보상, 프로모션)는 수동 등급(`MANUAL_GRADE_YN`)을 쓴다 (35-4, C-36).'),
 ('MANUAL_VIP_REASON_CN','수동 VIP 지정 사유','Manual VIP Designation Reason Description','VARCHAR(167)','Y','','CK (테이블 수준)','관리자가 `VIP_MANUAL`로 지정할 때 입력한다. 유형이 `VIP_MANUAL`이면 필수, 아니면 NULL (C-37, C-44).'),
 ('MANUAL_VIP_END_DT','수동 지정 VIP 만료 일자','Manual VIP Expiration Date','DATE','Y','','CK (테이블 수준)','지나면 일 배치가 사유와 함께 NULL로 바꾸고 유형을 되돌린다. 유효한 인플루언서 승인(승인 상태 `APPROVED`, 만료일 전)이 있으면 `INFLUENCER`로, 없으면 `GENERAL`로 되돌린다 (특수 자격 만료 32-4와 같은 배치, C-42). 유형이 `VIP_MANUAL`이 아니면 NULL (C-37). `VIP_MANUAL`이면 필수다. 무기한 지정은 허용하지 않으므로 계속 대우하려면 만료 전에 관리자가 연장한다 (C-38).'),
 yn('EMPLOYEE_YN','임직원 여부','Employee Flag','N','다른 유형과 겹칠 수 있어 따로 둔다 (11-2 B). Y면 임직원 할인 한도 테이블 사용. 회사 이메일 인증을 마치면 관리자 승인 없이 바로 Y가 된다. 특수 자격 신청 컬럼은 쓰지 않는다 (C-41).'),
 ('EMPLOYEE_VERIFIED_AT','임직원 회사 이메일 인증 완료 일시','Employee Company Email Verified At',TS,'Y','','CK (테이블 수준)','회사 도메인 메일 인증 시각. 회사 메일 주소는 저장하지 않음 (32-3 A). `EMPLOYEE_YN = Y`이면 필수 (C-44).'),
 ('EMPLOYEE_COMPANY_EMAIL_HASH','임직원 인증 회사 이메일 주소 중복 검사용 해시','Employee Verification Company Email Duplicate Check Hash','BINARY(32)','Y','','UK, CK (테이블 수준)','임직원 인증에 쓴 회사 이메일(소문자·공백 제거로 정규화)의 HMAC-SHA256. 원문은 저장하지 않는다 (32-3). 회사 이메일 하나로 여러 계정을 인증해 할인 한도가 늘어나는 것을 막으려고 UK를 건다. 재인증(32-4) 때 다시 계산한다. 자격이 해제되거나 탈퇴하면 NULL로 바꿔 다른 계정이 쓸 수 있게 한다'
   '(탈퇴 확정 때는 `EMPLOYEE_YN`을 N으로 바꾸고 인증 일시·재인증 기한과 함께 비운다, C-186 A). `EMPLOYEE_YN = Y`이면 필수, N이면 NULL (C-44). 원문이 없어 배치로 다시 계산할 수 없으므로 `HASH_KEY_VER` 대상이 아니다. HMAC 키를 바꾸면 다음 재인증 때 새 키로 바뀌고, 그 기간(최대 1년)에는 두 키로 모두 중복 검사한다 (C-39). [확정 2026-11-23]'),
 ('EMPLOYEE_REVERIFICATION_DUE_DT','임직원 자격 재인증 기한 일자','Employee Qualification Reverification Due Date','DATE','Y','','CK (테이블 수준)','인증일 + 1년. 지나면 일 배치가 임직원 자격을 해제 (32-4 B). `EMPLOYEE_YN = Y`이면 필수 (C-44).'),
 ('QUALIFICATION_APPLICATION_TYPE_CD','특수 자격 신청 유형 코드','Special Qualification Application Type Code','VARCHAR(30)','Y','','CK (값 목록), CK (테이블 수준)','진행 중이거나 마지막으로 신청한 특수 자격 (32-2 A). 지금은 인플루언서 전용이다. 임직원은 신청 흐름 없이 회사 이메일 인증으로 자격을 받는다 (C-41). 승인 상태·신청 일시와 함께 NULL이거나 함께 NOT NULL이다. 신청한 적이 없는 회원은 셋 다 NULL (C-99).'),
 ('QUALIFICATION_APPLIED_AT','특수 자격 신청 일시','Special Qualification Applied At',TS,'Y','','CK (테이블 수준)','신청 유형·승인 상태와 함께 채운다 (C-99). 재신청하면 덮어쓴다.'),
 ('INFLUENCER_SNS_CHANNEL_CD','인플루언서 자격 신청 SNS 채널 코드','Influencer Application SNS Channel Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','심사한 SNS 채널. 값은 `SYS_CODE`(인플루언서 SNS 채널 그룹). 신청 유형이 `INFLUENCER`일 때만 값을 둔다. 신청 때 받은 값의 스냅샷이고 재신청하면 덮어쓴다 (32-2 A). 승인되면 자격이 유지되는 동안 보관하고, 승인 상태가 만료(`EXPIRED`)·해제(`REVOKED`)·반려(`REJECTED`)·신청 취소(`CANCELED`)가 되면 즉시 NULL. 탈퇴 확정 때 신청 유형·승인 상태·신청 일시 등 특수 자격 값과 함께 NULL (C-40, C-43, C-186 A). [확정 2026-11-23]'),
 ('INFLUENCER_SNS_ACCOUNT_URL','인플루언서 자격 신청 SNS 계정 주소','Influencer Application SNS Account URL','VARCHAR(500)','Y','','CK (테이블 수준)','심사한 SNS 계정 주소. 평문이다 (C-72). 검색하지 않으므로 인덱스는 두지 않는다. 신청 유형이 `INFLUENCER`일 때만 값을 둔다. 신청 때 받은 값의 스냅샷이고 재신청하면 덮어쓴다 (32-2 A). 승인되면 자격이 유지되는 동안 보관하고, 승인 상태가 만료(`EXPIRED`)·해제(`REVOKED`)·반려(`REJECTED`)·신청 취소(`CANCELED`)가 되면 즉시 NULL. 탈퇴 확정 때 신청 유형·승인 상태·신청 일시 등 특수 자격 값과 함께 NULL (C-40, C-43, C-186 A). [확정 2026-11-23]'),
 ('INFLUENCER_FOLLOWER_CNT','인플루언서 자격 신청 당시 팔로워 수','Influencer Follower Count at Application','BIGINT','Y','','CK (테이블 수준)','신청 때 확인한 팔로워·구독자 수. 신청 유형이 `INFLUENCER`일 때만 값을 둔다. 신청 때 받은 값의 스냅샷이고 재신청하면 덮어쓴다 (32-2 A). 승인되면 자격이 유지되는 동안 보관하고, 승인 상태가 만료(`EXPIRED`)·해제(`REVOKED`)·반려(`REJECTED`)·신청 취소(`CANCELED`)가 되면 즉시 NULL. 탈퇴 확정 때 신청 유형·승인 상태·신청 일시 등 특수 자격 값과 함께 NULL (C-40, C-43, C-186 A). [확정 2026-11-23]'),
 ('QUALIFICATION_APPROVAL_STATUS_CD','특수 자격 승인 상태 코드','Special Qualification Approval Status Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','신청·승인·반려·만료·해제·신청 취소 (C-43). 변경 이력은 `SYS_STATUS_HIST`. 승인(`APPROVED`)하면 회원 유형을 `INFLUENCER`로 바꾼다. 현재 유형이 `VIP_MANUAL`이면 그대로 두고, VIP가 끝날 때 C-42에 따라 `INFLUENCER`로 돌아온다 (C-97). 해제(`REVOKED`)하면 만료와 같이 현재 유형이 `INFLUENCER`일 때만 `GENERAL`로 되돌린다 (C-98).'),
 ('QUALIFICATION_APPROVER_ADMIN_USER_ID','특수 자격 승인 관리자 식별 번호','Special Qualification Approver Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`, CK (테이블 수준)','승인·반려한 관리자. 승인 상태가 `APPROVED`이면 필수 (C-44). 관리자 `SYS_ADMIN_USER.ADMIN_USER_ID` FK (관리자 AD-1 A, C-273 A).'),
 ('QUALIFICATION_APPROVED_AT','특수 자격 승인 또는 반려 처리 일시','Special Qualification Decision At',TS,'Y','','CK (테이블 수준)','승인 상태가 `APPROVED`이면 필수 (C-44).'),
 ('QUALIFICATION_END_DT','특수 자격 만료 일자','Special Qualification Expiration Date','DATE','Y','','CK (테이블 수준)','지나면 일 배치가 승인 상태를 `EXPIRED`로 바꾸고, 현재 유형이 `INFLUENCER`일 때만 `GENERAL`로 되돌린다. 수동 지정 VIP로 바뀐 회원은 유형을 그대로 둔다 (32-4 B, C-42). 승인 상태가 `APPROVED`이면 필수이며 무기한 승인은 허용하지 않는다 (C-44).'),
 ('QUALIFICATION_REJECTION_REASON_DESC','특수 자격 반려 사유','Special Qualification Rejection Reason Description','VARCHAR(334)','Y','','CK (테이블 수준)','승인 상태가 `REJECTED`이면 필수 (C-44). 탈퇴 확정 때 승인 상태와 함께 NULL (C-186 A).'),
 ('QUALIFICATION_REVOCATION_REASON_DESC','특수 자격 해제 사유','Special Qualification Revocation Reason Description','VARCHAR(334)','Y','','CK (테이블 수준)','승인 뒤 만료일 전에 관리자가 계약을 끊은 이유. 승인 상태가 `REVOKED`이면 필수. 다시 신청하면 NULL로 지운다. 해제한 관리자와 시각은 `SYS_STATUS_HIST`의 상태 변경 기록으로 남고, 승인자·승인 일시 컬럼은 승인 기록으로 그대로 둔다 (C-46). 탈퇴 확정 때 승인 상태와 함께 NULL (C-186 A). [확정 2026-11-23]'),
]
M += [
 yn('ORDER_RESTRICTED_YN','주문 제한 중 여부 (제재 캐시)','Order Restricted Flag (Sanction Cache)','N','`MBR_SANCTION`에서 현재 유효한 주문 제한이 있으면 Y. 제재 등록·종료 때와 배치로 갱신 (12번 보충 B).'),
 yn('COUPON_POINT_RESTRICTED_YN','쿠폰·적립금 사용 제한 중 여부 (제재 캐시)','Coupon and Point Usage Restricted Flag (Sanction Cache)','N','같은 방식.'),
 yn('REVIEW_RESTRICTED_YN','리뷰 작성 제한 중 여부 (제재 캐시)','Review Writing Restricted Flag (Sanction Cache)','N','같은 방식.'),
 yn('PAYMENT_RESTRICTED_YN','결제 제한 중 여부 (제재 캐시)','Payment Restricted Flag (Sanction Cache)','N','같은 방식. 연속 결제 실패 자동 제한(46-2)도 여기 반영.'),
 yn('INQUIRY_RESTRICTED_YN','문의 작성 제한 중 여부 (제재 캐시)','Inquiry Writing Restricted Flag (Sanction Cache)','N','같은 방식.'),
 yn('SANCTION_REVIEW_TARGET_YN','반품 남용 제재 검토 대상 여부','Return Abuse Sanction Review Target Flag','N','반품률이 기준을 넘으면 배치가 Y로 표시하고 관리자가 확인 (12-4 B).'),
]
M += [
 ('GRADE_ID','현재 등급 기준 ID','Current Member Grade Version Identifier',ID,'N','','FK → `MBR_GRADE`','현재 적용 등급 버전. 월 배치나 수동 조정으로 바뀜 (14-1). 가입할 때는 가입일에 적용 중이고 사용 중인 버전 중 서열이 가장 낮은 행을 넣는다 (C-102 A). 탈퇴 확정 뒤에도 통계용으로 남긴다 (C-185 A). '
  '등급 기준 새 버전의 시작일 0시에는 배치가 같은 등급 코드의 옛 버전을 가리키는 회원(수동 등급 회원 포함)을 새 버전으로 일괄 변경한다 (C-164 A). 이 배치는 2차이고, 1차에는 새 버전을 넣는 Flyway 파일이 같은 파일에서 같은 UPDATE를 한다 (C-306 B). '
  '같은 등급 안의 버전 이동이라 `GRADE_APPLIED_AT`과 등급 변경 이력은 바꾸지 않는다 [제안: 결정 항목 아님].'),
 ('GRADE_APPLIED_AT','등급 적용 일시','Current Member Grade Applied At',TS,'N','CURRENT_TIMESTAMP(6)','','현재 등급이 적용된 시각. 가입 때 가입 시각을 넣고, 월 배치·수동 지정·수동 등급 만료로 등급이 바뀔 때마다 갱신한다. 마이페이지에 "실버 등급 (2027.03.01부터)"처럼 적용일을 보여 준다. 등급이 실제로 바뀐 최근 등급 변경 이력 행과 같은 값이다(같은 등급의 기간 연장은 이력만 남기고 이 값은 그대로, C-104 A, C-302 A). 탈퇴 확정 뒤에도 통계용으로 남긴다 (C-185 A).'),
 yn('MANUAL_GRADE_YN','수동 등급 지정 여부','Manually Assigned Grade Flag','N','Y면 월 배치가 등급을 바꾸지 않는다 (35-4 B). 같은 등급 체계 안의 일시 승급(보상, 프로모션)용이다. 등급과 다른 혜택 체계를 받는 별도 회원군은 유형 `VIP_MANUAL`로 지정한다 (35-4, C-36).'),
 ('MANUAL_GRADE_REASON_CN','수동 등급 지정 사유','Manual Grade Assignment Reason Description','VARCHAR(167)','Y','','CK (테이블 수준)','`MANUAL_GRADE_YN = Y`이면 필수 (C-44), N이면 NULL (C-166 A). 수동 등급이 끝나면 지정 사유는 등급 변경 이력 메모에 남는다.'),
 ('MANUAL_GRADE_END_DT','수동 등급 만료 일자','Manual Grade Expiration Date','DATE','Y','','CK (테이블 수준)','`MANUAL_GRADE_YN = Y`이면 필수, N이면 NULL (C-38, C-166 A). 무기한 수동 등급은 허용하지 않는다. '
  '이 날까지 수동 등급이고, 다음 날 00:10 일 배치 `MBR_MANUAL_GRADE_EXPIRY`가 등급 변경 이력에서 수동 지정 전 마지막 행(가입·월 배치·병합)의 등급으로 돌려놓는다 (C-303 A). 다시 산정한 등급이 더 높으면 다음 월 배치(2차)가 올린다. '
  '강등이 없으므로(35-3) 수동 지정 전보다 낮아지지 않는다 (C-165 B). 이 컬럼과 사유는 NULL로 바꾼다. 화면은 내일부터 1년 뒤까지 받는다 (앱 검사).'),
]
M += [
 ('TOTAL_PURCHASE_CONFIRMED_AMT','누적 구매 확정 금액 (원화, 실적 캐시)','Total Purchase Confirmed Amount (KRW, Statistics Cache)','DECIMAL(15,0)','N','0','CK (>= 0)','가입 이후 구매 확정 금액 합계. 일 배치 (15-3 B).'),
 ('FIRST_PURCHASE_DT','첫 구매 확정 일자','First Purchase Confirmed Date','DATE','Y','','',''),
 ('LAST_PURCHASE_DT','최근 구매 확정 일자','Last Purchase Confirmed Date','DATE','Y','','','이탈 고객 추출(R)에 쓴다.'),
 ('RETURN_RT','반품률 (퍼센트, 실적 캐시)','Return Rate (Percent, Statistics Cache)','DECIMAL(5,2)','N','0','CK (0~100)','반품 남용 탐지(12-4)에 쓴다. 계산 기준(수량·금액)은 주문 도메인에서 확정.'),
 ('RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT','최근 12개월 구매 확정 금액 (원화, 실적 캐시)','Recent Twelve Month Purchase Confirmed Amount (KRW)','DECIMAL(15,0)','N','0','CK (>= 0)','등급 산정과 등급 안내에 쓴다 (14, 15-2 F).'),
 ('PURCHASE_STATISTICS_CALCULATED_AT','구매 실적 캐시 최종 계산 일시','Purchase Statistics Last Calculated At',TS,'Y','','','일 배치 계산 시각 (C-247 A로 둠).'),
]
CONSENT = [
 ('MARKETING_PRIVACY_COLLECTION','마케팅 목적 개인정보 수집·이용','Marketing Purpose Personal Information Collection'),
 ('ADVERTISING_SMS','광고성 정보 SMS·LMS 수신','Advertising SMS and LMS Reception'),
 ('ADVERTISING_EMAIL','광고성 정보 이메일 수신','Advertising Email Reception'),
 ('ADVERTISING_PUSH','광고성 정보 앱 푸시 수신','Advertising App Push Reception'),
 ('NIGHT_ADVERTISING','야간(21시~8시) 광고성 정보 수신','Night-Time Advertising Reception'),
 ('BODY_INFORMATION','체형 정보 수집·이용','Body Information Collection'),
 ('ADVERTISING_PLATFORM_SHARE','맞춤형 광고를 위한 개인정보 제3자 제공','Third-Party Provision for Personalized Advertising'),
 ('ANALYTICS_OVERSEAS_TRANSFER','행동 분석 정보 국외 이전','Overseas Transfer of Behavior Analytics Data'),
 ('REFUND_ACCOUNT_STORAGE','환불 계좌 보관','Refund Account Storage'),
 ('PURCHASE_PERSONALIZATION','구매 기록으로 맞춤 추천','Purchase-Based Personalization'),  # 회원 C-407 A (2026-12-25): 켬과 거둠의 이력. 가입 때는 행을 만들지 않고, 행이 없으면 꺼짐이다
 ('PERSONALIZED_EXHIBITION','구매 기록으로 맞춤 기획전','Purchase-Based Personalized Exhibition'),  # 회원 C-408 A와 개인화글 조건 2 (2026-12-25 15:13): 맞춤 추천, 맞춤 기획전, 광고 수신을 따로 받는다. 구매 관심 태그는 이 동의로만 붙는다. 행이 없으면 꺼짐
]
# 동의 컬럼 25개는 `MBR_CONSENT`로 옮김 (17-1 변경, 법률 L9 후속 3 C)
M += [
 yn('RESTOCK_NOTIFICATION_YN','재입고 알림 수신 여부','Restock Notification Reception Flag','Y','정보성 주제 (18-2).'),
 yn('LAUNCH_NOTIFICATION_YN','발매 알림 수신 여부','Launch Notification Reception Flag','Y','정보성 주제 (18-2와 같음). 발매 알림 신청(`MBR_LAUNCH_NOTIFICATION_REQUEST`)은 이 값이 Y일 때만 보낸다. '
    '꺼져 있어도 신청은 남기고, 꺼진 상태에서 신청하면 켜야 받는다고 안내한다(재입고 R-2 B와 같음). 재입고 수신 여부와 따로 켜고 끈다 (상품 PC-43 A, C-250 A).'),
 yn('PRICE_DROP_NOTIFICATION_YN','위시 상품 가격 인하 알림 수신 여부','Wishlist Price Drop Notification Reception Flag','N','광고성 주제. 이 값과 광고 동의가 모두 Y일 때만 발송 (18-2).'),
 yn('REVIEW_REQUEST_NOTIFICATION_YN','리뷰 작성 요청 알림 수신 여부','Review Request Notification Reception Flag','N','정보성 알림(알림 NT-45 A): 이 설정만 Y이면 보낸다. 광고 동의는 확인하지 않고, 적립·혜택 문구는 넣지 않는다. 광고성 여부는 [확인 필요: 법무] (C-282 A).'),
 yn('POINT_EXPIRATION_NOTIFICATION_YN','적립금 소멸 예정 알림 수신 여부','Point Expiration Notification Reception Flag','Y','정보성 주제.'),
 yn('GRADE_CHANGE_NOTIFICATION_YN','등급 변경 알림 수신 여부','Grade Change Notification Reception Flag','Y','정보성 주제.'),
 yn('PERSONALIZATION_REJECTED_YN','개인화 거부 여부','Personalization Rejected Flag','N','Y면 선호 추론, 개인화 정렬, 외부 광고 전송에서 제외 (38-10-2). 결정 때 이름은 `PERSONALIZATION_YN`이었으나 뜻을 분명히 하려고 바꿨다 (C-248 A).'),
]
M += [
]
M += [
 ('HEIGHT_CM_VAL','키 (센티미터, 정수)','Height in Centimeters','INT','Y','','CK (100~230)','정확한 수치 (24-3 A). 체형 동의를 철회하면 NULL (24-7 C). 탈퇴가 확정되면 설정 행째 지운다 (C-172 A).'),
 ('WEIGHT_KG_VAL','몸무게 (킬로그램, 정수)','Weight in Kilograms','INT','Y','','CK (25~250)','같은 방식.'),
 ('USUAL_TOP_SIZE_CD','평소 상의 사이즈 코드','Usual Top Size Code','VARCHAR(20)','Y','','','`SYS_CODE` 상의 사이즈 그룹에서 회원 선택 가능 값(XS~XXL)만 고른다. 그룹은 상품과 함께 쓴다 (24-9-3 B, 상품 컬럼 검토 PC-14 A, R-7 C).'),
 ('USUAL_BOTTOM_SIZE_CD','평소 하의 사이즈 코드','Usual Bottom Size Code','VARCHAR(20)','Y','','',''),
 ('USUAL_WAIST_SIZE_CD','평소 허리 사이즈 코드 (인치)','Usual Waist Size Code (Inch)','VARCHAR(20)','Y','','','공통코드 허리 사이즈 그룹에서 회원 선택 가능 값(24~40인치)만 고른다 (R-7 C).'),
 ('USUAL_SHOE_SIZE_CD','평소 신발 사이즈 코드 (밀리미터)','Usual Shoe Size Code (Millimeter)','VARCHAR(20)','Y','','','공통코드 신발 사이즈 그룹에서 회원 선택 가능 값(220~300mm)만 고른다 (R-7 C).'),
 ('BODY_REVIEW_DISCLOSURE_CD','리뷰 체형 공개 범위 코드','Review Body Information Disclosure Code','VARCHAR(20)','N',"'RANGE'",'CK (값 목록)','리뷰에 체형을 어떻게 보일지 회원 설정 (24-8 B).'),
 ('TOP_SIZE_ADJUSTMENT_VAL','상의 사이즈 추천 보정 값 (사이즈 단계)','Top Size Recommendation Adjustment Value','INT','N','0','CK (-3~3)','사이즈 피드백으로 계산한 보정값. 예: -1 = 한 사이즈 작게 (24-11-3).'),
 ('BOTTOM_SIZE_ADJUSTMENT_VAL','하의 사이즈 추천 보정 값 (사이즈 단계)','Bottom Size Recommendation Adjustment Value','INT','N','0','CK (-3~3)',''),
]
M += [
 ('DORMANT_CONVERTED_AT','휴면 전환 일시','Dormant Transition At',TS,'Y','','CK (테이블 수준)','1년 동안 로그인이 없으면 일 배치가 전환 (27-1, 27-2). 휴면 해제 뒤에도 마지막 전환 시각으로 남긴다 (C-136 A). 상태가 정상·정지·탈퇴 유예인데 이 값이 있으면 휴면에서 돌아온 회원이라 `DORMANT_RELEASED_AT`이 있어야 한다 (C-139 A). 휴면 전환은 사전 안내 일시 + 30일(정책값 `DORMANT_ADVANCE_NOTICE`)이 지난 회원만 하고, 안내가 늦으면 전환도 늦춘다. 휴면이면 이 값 ≥ 안내 일시 + 30일 (C-148 B, 재확인 A).'),
 ('DORMANT_NOTICE_PROCESSED_AT','휴면 전환 사전 안내 처리 일시','Dormant Advance Notice Processed At',TS,'Y','','CK (테이블 수준)','30일 전 안내(27-4)를 처리한 시각. 연락처가 하나도 없어 보내지 못하면 그렇게 판정한 시각을 넣는다(실제 발송 결과는 알림 도메인 발송 이력) (C-144 A). 안내 대상은 `DORMANT_NOTICE_PROCESSED_AT IS NULL OR DORMANT_NOTICE_PROCESSED_AT < LAST_ACTIVITY_AT`이다. 안내 뒤 다시 이용한 회원은 다음 휴면 전에 다시 안내받는다. 휴면 판정과 같은 기준(최근 이용 일시, C-30)이라 로그인·재발급 처리는 이 값을 건드리지 않는다 (C-137 A). 휴면이면 NOT NULL이고 최근 이용 일시보다 앞설 수 없다(옛 안내로 전환 금지) (C-144 A). 휴면 전환 일시는 이 값 + 30일 이후여야 한다 (C-148 B, 재확인 A). 이름은 후보(뜻은 처리 일시).'
  ' 수신처가 없으면 판정 시각은 알림 발송 안 함(수신처 없음 `RECIPIENT_MISSING`) 행이 만들어진 시각이고, 보낸 경우는 알림 결과 반영이 결과 확정 트랜잭션에서 도달 시각(도달 결과가 없으면 업체 접수 시각)을 쓴다 (C-264 A, C-265 A, 알림 NT-15 A·NT-19 A).'),
 ('DORMANT_RELEASED_AT','휴면 해제 일시','Dormant Released At',TS,'Y','','CK (테이블 수준)','본인인증으로 휴면을 해제한 시각. `DORMANT_CONVERTED_AT`은 마지막 전환 시각으로 남긴다. 다시 휴면이 되면 `DORMANT_CONVERTED_AT`을 새로 쓰고 이 값은 NULL. 휴면 복귀 회원 대상 추출에 쓴다 (C-136 A). 해제 때 상태(`DORMANT` → `ACTIVE`/`SUSPENDED`), 이 값, 최근 이용 일시를 한 UPDATE로 바꾼다 (C-145 A). 상태가 정상·정지·탈퇴 유예이고 `DORMANT_CONVERTED_AT`이 있으면 NOT NULL (C-139 A). 휴면 중 직권·사망 탈퇴한 회원은 해제 없이 탈퇴라 NULL일 수 있다 (C-149 A).'),
 ('WITHDRAWAL_REQUESTED_AT','탈퇴 신청 일시','Withdrawal Requested At',TS,'Y','','CK (테이블 수준)','본인 탈퇴는 7일 유예 시작 (39-3), 직권·사망 탈퇴는 처리 시각 (C-131 A, C-149 A). 철회하면 NULL (C-125 A). 탈퇴 확정 뒤에도 탈퇴 처리 기록으로 남긴다 (C-133 A, 28-1 변경). 휴면 회원은 본인인증으로 휴면을 해제하고 정보를 되돌린 뒤 신청한다. 휴면 상태에서 바로 탈퇴하는 경로는 직권·사망 탈퇴뿐이다 (C-143 A, C-149 A). 신청 때 예치금 잔액이 있으면 출금 요청 행을 자동으로 만들고 계좌를 스냅샷한 뒤, 결제 관련 값을 NULL로 바꾼다 (법률 L2-1, L2-2, 47-2 B).'),
 ('WITHDRAWAL_SCHEDULED_AT','탈퇴 확정 예정 일시','Withdrawal Scheduled At',TS,'Y','','CK (테이블 수준)','본인 탈퇴의 신청 시각 + 유예 기간(정책값 `WITHDRAWAL_GRACE_PERIOD`, 7일 = 7×24시간). 일자가 아니라 시각이라 밤에 신청해도 유예가 7일보다 짧아지지 않는다 (C-127 A, `WITHDRAWAL_SCHEDULED_DT`에서 바꿈). 확정 배치는 `예정 일시 <= CURRENT_TIMESTAMP(6) AND 상태 = WITHDRAWAL_PENDING` 조건부 UPDATE로, 철회는 `예정 일시 > CURRENT_TIMESTAMP(6)` 조건으로 처리해 둘이 겹쳐도 한쪽만 성공한다. 기간 계산은 애플리케이션이 정책값으로 하고 DB는 신청 일시보다 뒤인지만 검사한다 (C-128 B). 예정 시각이 지나도 결제 완료부터 구매 확정 전까지인 주문 상품이나 끝나지 않은 환불 요청이 있으면 확정 배치가 확정을 미루고 다음 실행에서 다시 본다(이 값은 그대로, C-297 A). 직권·사망 탈퇴는 NULL (C-131 A, C-149 A). 철회하면 NULL (C-125 A). 예치금 출금이 끝나지 않아도 이 시각이 지나면 확정한다. 미반환 건은 고객센터가 처리하고, 연락처는 `SYS_PII_ARCHIVE`에 둔다 (법률 L2-3, L2-4).'),
 ('WITHDRAWN_AT','탈퇴 확정 일시','Withdrawal Confirmed At',TS,'Y','','CK (테이블 수준)','비식별화가 끝난 시각 (27-5). 통계용으로 유지 (28-1). 상태가 `WITHDRAWN`이면 NOT NULL, 그 밖에는 NULL (C-126 A). 신청 일시보다, 본인 탈퇴는 예정 일시보다 앞설 수 없다(약속한 유예 보장) (C-138 A).'),
 ('WITHDRAWAL_TYPE_CD','탈퇴 유형 코드','Withdrawal Initiation Type Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','누가 탈퇴를 시작했는지. 회원 측 신청(`SELF`, 앱·웹 신청, 고객센터 대리 접수, 대리인 요청 모두, C-151 A) / 운영자 직권(`ADMIN`, 약관 중대 위반·부정 이용·명의도용 확인으로 이용 계약 해지) / 사망(`DECEASED`, 유족이 알려 와 정리, C-149 A). 탈퇴 유예·탈퇴이면 NOT NULL이고, 탈퇴 유예는 `SELF`만. 직권·사망 탈퇴는 유예 없이 바로 확정한다 (C-131 A, C-149 A). 고객센터가 접수한 `SELF`의 상담원은 상태 이력(`SYS_STATUS_HIST`)의 행위자와 관리자 작업 로그에, 대리인 증빙은 고객센터 상담 기록에 남긴다 (C-151 A). 해지 사유와 통지 절차는 약관에 둔다(DB 설계 범위 밖). 1차 본인 탈퇴 신청이 `SELF`를 채우므로 차수는 1차다. `ADMIN`·`DECEASED` 값과 처리 관리자, 직권 사유는 2차에 쓴다 (C-142 A, C-149 A).'),
 ('WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID','직권·사망 탈퇴 처리 관리자 ID','Administrator Identifier for Administrative or Deceased Withdrawal',ID,'Y','','FK → `SYS_ADMIN_USER`, CK (테이블 수준)','직권·사망 탈퇴를 처리한 관리자. `ADMIN`·`DECEASED`이면 NOT NULL, `SELF`이면 NULL(고객센터 접수 상담원은 상태 이력에 남김) (C-131 A, C-149 A, C-151 A). 탈퇴 확정 뒤에도 처리 근거로 남긴다 (C-133 A). 관리자 `SYS_ADMIN_USER.ADMIN_USER_ID` FK (관리자 AD-1 A, C-273 A).'),
 ('WITHDRAWAL_REASON_CD','탈퇴 사유 코드','Withdrawal Reason Code','VARCHAR(30)','Y','','CK (테이블 수준)','본인 탈퇴는 탈퇴 화면에서 고른 사유(고르지 않으면 NULL), 직권 탈퇴는 직권 사유(`ADMIN_TERMS_VIOLATION`, `ADMIN_FRAUD`, `ADMIN_IDENTITY_MISUSE`, 필수), 사망 탈퇴는 NULL (C-149 A, C-150 A). 값은 `SYS_CODE` (C-131 A): 본인 사유 14개 (C-153 B, 하나만 고름 C-154 A), 직권 사유 3개 (세분은 2차 제재 때, C-155 A). 본인 사유 목록은 CHECK에 열거하지 않고 애플리케이션이 공통코드로 검증한다 (C-156 A). 철회하면 NULL (C-125 A). 탈퇴 확정 뒤에도 통계용으로 남긴다 (C-133 A, 28-1 변경).'),
 ('WITHDRAWAL_REASON_CN','기타 탈퇴 사유','Withdrawal Reason Other Description','VARCHAR(167)','Y','','CK (테이블 수준)','사유가 기타(`OTHER`)일 때 회원이 직접 쓴 문장 (바이트 기준, 한글 약 160자). 탈퇴 유예이고 사유가 `OTHER`이면 공백이 아닌 값 필수, 사유가 `OTHER`가 아니거나 NULL이면 NULL. 자유 입력이라 개인정보가 섞일 수 있어 유예 동안 VOC로 집계하고 탈퇴 확정 때 NULL. 철회해도 NULL (C-132 A).'),
 ('WITHDRAWAL_REVOCATION_PROMPTED_AT','탈퇴 철회 안내 일시','Withdrawal Revocation Prompted At',TS,'Y','','CK (테이블 수준)','유예 중 첫 로그인 때 탈퇴 철회 여부를 물은 시각 (39-4 변경, 법률 L6). 로그인 때 `SET 이 값 = CURRENT_TIMESTAMP(6) WHERE 상태 = WITHDRAWAL_PENDING AND 이 값 IS NULL AND WITHDRAWAL_SCHEDULED_AT > CURRENT_TIMESTAMP(6)` 조건부 UPDATE로 1행이 바뀐 세션에만 안내해 동시 로그인에도 한 번만 묻는다. 예정 시각이 지나 확정 배치를 기다리는 회원에게는 안내도 "탈퇴 철회" 버튼도 보이지 않고 "탈퇴 처리 중"만 알린다 (C-146 A). 탈퇴 유예가 아니면 NULL (철회·확정 때 NULL) (C-129 A).'),
 ('WITHDRAWAL_REVOKED_AT','탈퇴 철회 일시','Withdrawal Revoked At',TS,'Y','','','유예 중 마지막으로 탈퇴를 철회한 시각. 철회할 때 신청 일시·예정 일시·구분·사유·기타 내용·안내 일시를 NULL로 바꾸고 이 값을 채운다. 신청·철회를 되풀이한 경위는 `SYS_STATUS_HIST`로 본다 (C-125 A). 철회 뒤 상태는 유효한 전체 정지 제재 행이 있으면 `SUSPENDED`, 없으면 `ACTIVE` (C-130 A, 휴면 해제 C-4와 같음).'),
 ('REJOIN_BENEFIT_RESTRICTION_END_DT','재가입 신규 혜택 제한 종료일','Rejoin Benefit Restriction End Date','DATE','Y','','CK (테이블 수준)','탈퇴 확정일 + 정책값 `REJOIN_BENEFIT_RESTRICTION`(6개월). 계산은 애플리케이션이 하고 DB는 탈퇴 확정일보다 뒤인지만 검사한다 (C-128 B). 탈퇴이면 NOT NULL (C-133 A). 이 날까지(당일 포함) 같은 CI로 재가입하면 신규 혜택을 주지 않는다 (39-1 C, 39-2 B). 가입 때 복사 조건은 `이 값 >= 가입일`이다. 명의도용 확인 직권 탈퇴(`ADMIN_IDENTITY_MISUSE`)는 피해자에게 제한을 걸지 않으므로 이 값을 탈퇴 확정일(`DATE(WITHDRAWN_AT)`)로 둔다 (C-150 A, 재확인 A).'),
 ('REJOIN_CHECK_CI_HASH','재가입 확인용 CI 해시','Withdrawn Member CI Hash for Rejoin Check','BINARY(32)','Y','','IX, CK (테이블 수준)','탈퇴 확정 때 `CI_HASH`에서 옮겨 온 값 (이름은 후보). 탈퇴가 아니면 NULL(병합 포함, C-140 A). 명의도용 확인 직권 탈퇴는 이 CI가 피해자의 것이라 옮기지 않고 NULL (C-150 A). 새 가입자의 CI 해시로 이 컬럼을 찾아, 재가입 신규 혜택 제한 만료 일자 전이면 신규 혜택을 주지 않는다 (39-1 C, 39-2 B). 만료 일자가 지나면(`REJOIN_BENEFIT_RESTRICTION_END_DT < CURRENT_DATE`, 만료 다음 날부터) 일 배치가 NULL로 바꾼다 (28-2 변경). 일반 IX라 함수 인덱스처럼 조회 식을 맞출 필요가 없다 (C-100 C). 조회는 가입 때 한 번만 하고 결과는 새 회원 행의 `NEW_MEMBER_BENEFIT_RESTRICTION_END_DT`에 복사한다 (C-134 A).'),
 ('NEW_MEMBER_BENEFIT_RESTRICTION_END_DT','신규 가입 혜택 제한 종료일','New Member Benefit Restriction End Date','DATE','Y','','','재가입한 회원 행에 둔다. 가입 때 같은 CI 해시의 탈퇴 행(`REJOIN_CHECK_CI_HASH`) 중 재가입 신규 혜택 제한 만료 일자가 가입일 이후(`만료 일자 >= 가입일`, 가입 당일 만료도 포함)인 가장 늦은 값을 복사한다. 없으면 NULL. 가입 쿠폰, 첫 구매 쿠폰 등 신규 혜택은 이 값만 보고 판정한다(이 날까지 주지 않음). 옛 회원 ID는 복사하지 않는다(탈퇴 행이 다시 식별되지 않게) (C-134 A, 39-2).'),
]
M += [
 ('PAYMENT_PIN_HASH','결제 비밀번호 해시 (Argon2id)','Payment PIN Hash (Argon2id)','VARCHAR(255)','Y','','','6자리 PIN의 Argon2id 결과 문자열 (41-1 D). 탈퇴 신청 즉시 NULL (47-2 B). 비밀번호·PIN용 Argon2id 해시라 `_HASH`이지만 `VARCHAR(255)`다 (C-70 A).'),
 ('PAYMENT_PIN_FAIL_CNT','결제 비밀번호 연속 실패 횟수','Payment PIN Consecutive Failure Count','INT','N','0','CK (>= 0)','5회면 잠금 (41-2 A). 성공하면 0.'),
 ('PAYMENT_PIN_LOCKED_AT','결제 비밀번호 잠금 일시','Payment PIN Locked At',TS,'Y','','','본인인증으로만 해제.'),
 ('LAST_PAYMENT_METHOD_CD','최근 사용 결제 수단 코드','Last Used Payment Method Type Code','VARCHAR(30)','Y','','CK (값 목록)','주문서 미리 선택용 (42-2 B). 값 목록은 결제 `PAY_PAYMENT.PAYMENT_METHOD_CD`(결제결정 1-4 A)를 재사용하고, 값 목록 CK를 함께 고친다 (C-220 A). 공통코드는 `PAYMENT_METHOD` 그룹(결제가 재사용, C-225 B). 탈퇴 신청 즉시 NULL (47-2), 탈퇴 확정 때 상세 행째 지운다 (C-189 B).'),
 ('LAST_SAVED_PAYMENT_METHOD_ID','최근 사용 저장 결제수단 식별 번호','Last Used Saved Payment Method Identifier',ID,'Y','','FK → `MBR_SAVED_PAYMENT_METHOD` (ON DELETE SET NULL)','원클릭 카드로 결제했을 때만 시스템이 채운다. 단일 컬럼 FK에 ON DELETE SET NULL을 걸어, 결제수단을 물리 삭제하면(47-1) DB가 NULL로 바꾼다. 회원이 입력하는 값이 아니라 본인 결제수단 여부는 복합 FK로 막지 않는다 (C-67 A). 회원 설정 테이블로 옮겨(C-168 C) 회원과의 순환 FK가 없어졌으므로 테이블을 만들 때 FK를 함께 건다 (C-56의 `ALTER TABLE` 순서는 필요 없음).'),
 ('CONSECUTIVE_PAYMENT_FAIL_CNT','연속 결제 실패 횟수','Consecutive Payment Failure Count','INT','N','0','CK (>= 0)','기준을 넘으면 자동 결제 제한 (46-1, 46-2). 성공하면 0.'),
 ('LAST_PAYMENT_FAILED_AT','최근 결제 실패 일시','Last Payment Failed At',TS,'Y','','',''),
 ('REFUND_BANK_CD','환불 계좌 은행 코드','Refund Account Bank Code','VARCHAR(10)','Y','','','`SYS_CODE`(은행 그룹). 회원당 계좌 1개 (선행 결정 15-3-3). 탈퇴 신청 즉시 NULL.'),
 ('REFUND_ACCOUNT_NUMBER_ENC','환불 계좌 번호 암호문','Refund Account Number Ciphertext','VARBINARY(59)','Y','','','평문 최대 30바이트.'),
 ('REFUND_ACCOUNT_HOLDER_NM','환불 계좌 예금주 이름','Refund Account Holder Name','VARCHAR(50)','Y','','','평문 (회원 실명과 같은 기준, C-72). 계좌번호는 법정 암호화 대상이라 암호문으로 둔다.'),
 ('REFUND_ACCOUNT_VERIFIED_AT','환불 계좌 1원 인증 완료 일시','Refund Account One-Won Verification At',TS,'Y','','','43-2 C. 인증 코드는 `SYS_VERIFICATION_CODE`.'),
 ('REFUND_ACCOUNT_VERIFICATION_RESULT_CD','환불 계좌 인증 결과 코드','Refund Account Verification Result Code','VARCHAR(20)','Y','','CK (값 목록)','1원 인증 결과. 개명해 재인증하면 `REVERIFICATION_REQUIRED`로 바꾸고, 다음 환불·출금 전에 1원 인증을 다시 받는다 (C-17).'),
 ('CASH_RECEIPT_PURPOSE_CD','현금영수증 기본 발급 용도 코드','Default Cash Receipt Purpose Code','VARCHAR(20)','Y','','CK (값 목록)','소득공제·지출증빙 (44-1 D). 탈퇴 신청 즉시 NULL.'),
 ('CASH_RECEIPT_IDENTIFIER_TYPE_CD','현금영수증 기본 식별 번호 유형 코드','Default Cash Receipt Identifier Type Code','VARCHAR(20)','Y','','CK (값 목록)',''),
 ('CASH_RECEIPT_IDENTIFIER_NUMBER_ENC','현금영수증 기본 식별 번호 암호문','Default Cash Receipt Identifier Number Ciphertext','VARBINARY(49)','Y','','','휴대폰·카드·사업자번호. 암호화 대상 (25-1 B).'),
]
T.append(dict(
 t='MBR_MEMBER', ko='회원 기본 정보 및 계정 상태', en='Member Master with Account Status',  # C-168 C로 설정·캐시를 떼어 내 논리명을 바꿈 (제안)
 desc=('회원 1명당 1행. 계정 상태, 암호화 개인정보, 로그인·인증 상태, 휴면·탈퇴, 등급, 회원 유형, 최근 결제수단 유형을 담는다. 탈퇴하면 행은 남기고 개인정보를 NULL로 바꾼다 (27-5). '
      '특수 자격·제재 캐시·구매 실적은 `MBR_MEMBER_ELIGIBILITY`, 결제 설정·환불 계좌·알림·체형은 `MBR_MEMBER_SETTING`(둘 다 회원과 1:1, 2차)으로 나눴다 (C-168 C, 업무 컬럼 114 → 58).'),
 basis='1~47 전반', pk='대리 PK `AUTO_INCREMENT` (가입 INSERT 직후 같은 트랜잭션에서 `LAST_INSERT_ID()`로 생성자 컬럼을 채움, MY-1 A)', cache='-', delete='상태 코드 (`WITHDRAWN`) + 개인정보 NULL. 물리 삭제 없음', part='없음', keep='개인정보는 탈퇴 시 NULL, 분석용 식별자는 외부 분석 데이터 삭제가 끝난 때 NULL (C-135 A), `CI_HASH`는 탈퇴 확정 때 NULL이고 재가입 판별용 해시로 옮겨 6개월 뒤 NULL (C-100 C), 탈퇴 사유 기타 내용은 탈퇴 확정 때 NULL (C-132 A). 탈퇴 처리 기록(신청·예정·확정 일시, 구분, 직권 관리자, 사유 코드, 재가입 제한 만료일, C-133 A), 외부 분석 삭제 상태·요청·완료 확인 일시는 계속 유지', ldel=False, pii=True,
 cols=M,
 idx=['UK `UK_MBR_MEMBER_MEMBER_NO`, `UK_MBR_MEMBER_EMAIL_HASH`, `UK_MBR_MEMBER_MOBILE_PHONE_NUMBER_HASH`, `UK_MBR_MEMBER_CI_HASH`, `UK_MBR_MEMBER_NICKNAME_NM`, `UK_MBR_MEMBER_ANALYTICS_IDENTIFIER_VAL`', 'IX `IX_MBR_MEMBER_MEMBER_NAME_BIRTH_DATE_HASH` (관리자 이름·생년월일 검색, 휴면 회원 포함) [확정 2026-11-22]', 'IX `IX_MBR_MEMBER_MEMBER_NM` (활동 회원 이름 부분 검색, C-77)', 'IX `IX_MBR_MEMBER_MEMBER_NAME_MOBILE_PHONE_LAST_FOUR_DIGITS_HASH` (고객센터 이름·휴대폰 뒤 4자리 검색) [확정 2026-11-23]',
      'IX `IX_MBR_MEMBER_REJOIN_CHECK_CI_HASH` (재가입 신규 혜택 제한 판정, C-100 C)', 'IX `IX_MBR_MEMBER_GRADE_ID`, `IX_MBR_MEMBER_LAST_ACTIVITY_AT` (휴면 배치, C-30), `IX_MBR_MEMBER_BIRTH_MONTH_DAY_VAL` (생일 쿠폰), `IX_MBR_MEMBER_MEMBER_STATUS_CD`, `IX_MBR_MEMBER_WITHDRAWAL_SCHEDULED_AT` (탈퇴 확정 배치, C-127 A)', 'IX `IX_MBR_MEMBER_WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID` (FK 인덱스, C-131 A)', 'FK `FK_MBR_MEMBER_DEFAULT_DELIVERY_ADDRESS_ID` (`DEFAULT_DELIVERY_ADDRESS_ID`, `MEMBER_ID`) → `MBR_DELIVERY_ADDRESS` (`DELIVERY_ADDRESS_ID`, `MEMBER_ID`), ON DELETE 없음. IX `IX_MBR_MEMBER_DEFAULT_DELIVERY_ADDRESS_ID` (`DEFAULT_DELIVERY_ADDRESS_ID`, `MEMBER_ID`): 복합 FK 컬럼 전체를 앞쪽에 두어 배송지 삭제 때 회원 테이블 잠금을 피한다 (C-47, C-55)'],
 check=['상태가 `WITHDRAWAL_PENDING`이면 `WITHDRAWAL_REQUESTED_AT`, `WITHDRAWAL_SCHEDULED_AT` NOT NULL, `WITHDRAWAL_TYPE_CD IS NOT NULL AND WITHDRAWAL_TYPE_CD = SELF`, `WITHDRAWN_AT` NULL (C-126 A ①, C-131 A). 조건 컬럼인 상태 코드는 NOT NULL이고, 결과 쪽 비교는 `IS NOT NULL AND`로 써서 구분이 NULL이어도 통과하지 않는다 (2026-11-30 바로잡음: 처음 문장은 `= SELF`만 적어 구분 NULL이 UNKNOWN으로 통과했다, 규칙 4)', '상태가 `WITHDRAWN`이면 `WITHDRAWN_AT`, `WITHDRAWAL_REQUESTED_AT`, `WITHDRAWAL_TYPE_CD`, `REJOIN_BENEFIT_RESTRICTION_END_DT`, `ANALYTICS_DATA_DELETION_STATUS_CD` NOT NULL이고 `WITHDRAWAL_REASON_CN`, `WITHDRAWAL_REVOCATION_PROMPTED_AT` NULL (C-126 A ②, C-133 A, C-135 A, C-132 A, C-129 A). 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다', '상태가 `ACTIVE`, `SUSPENDED`, `DORMANT`이면 `WITHDRAWAL_REQUESTED_AT`, `WITHDRAWAL_SCHEDULED_AT`, `WITHDRAWN_AT`, `WITHDRAWAL_TYPE_CD`, `WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID`, `WITHDRAWAL_REASON_CD`, `WITHDRAWAL_REASON_CN`, `WITHDRAWAL_REVOCATION_PROMPTED_AT` NULL (철회하면 신청 값을 지움, C-126 A ③, C-125 A). 외부 분석 삭제 상태는 "탈퇴가 아니면 NULL" CHECK(C-141 A)가 맡는다. `MERGED`는 제약 없음. 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다', '상태가 `DORMANT`이면 `DORMANT_CONVERTED_AT` NOT NULL, `DORMANT_RELEASED_AT` NULL (C-126 A ④, C-136 A). 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다', '`WITHDRAWAL_TYPE_CD = SELF`이면 `WITHDRAWAL_SCHEDULED_AT` NOT NULL, `WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID` NULL이고 `WITHDRAWAL_REASON_CD`는 NULL이거나 직권 사유(`ADMIN_TERMS_VIOLATION`, `ADMIN_FRAUD`, `ADMIN_IDENTITY_MISUSE`)가 아님. `ADMIN`이면 `WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID` NOT NULL, `WITHDRAWAL_SCHEDULED_AT` NULL, `WITHDRAWAL_REASON_CD`는 직권 사유 중 하나 (NULL이면 막음, `IS NOT NULL AND IN`으로 씀) (C-131 A, C-150 A). `DECEASED`이면 `WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID` NOT NULL, `WITHDRAWAL_SCHEDULED_AT` NULL, `WITHDRAWAL_REASON_CD` NULL (C-149 A). 구분이 NULL이면 통과(필수 여부는 상태별 CHECK가 맡음)', '`WITHDRAWAL_SCHEDULED_AT > WITHDRAWAL_REQUESTED_AT`, `REJOIN_BENEFIT_RESTRICTION_END_DT > DATE(WITHDRAWN_AT)` (순서만 검사, 기간은 정책값으로 애플리케이션이 계산, C-128 B. 사유가 `ADMIN_IDENTITY_MISUSE`이면 대신 `= DATE(WITHDRAWN_AT)`, 제한 없음, C-150 재확인 A), `WITHDRAWN_AT >= WITHDRAWAL_SCHEDULED_AT`(본인 탈퇴를 예정보다 일찍 확정하지 못함), `WITHDRAWN_AT >= WITHDRAWAL_REQUESTED_AT`(직권 포함) (C-138 A). 각 비교는 한쪽이 NULL이면 통과(필수 여부는 상태별·구분별 CHECK가 맡음)', '상태가 `WITHDRAWAL_PENDING`이고 `WITHDRAWAL_REASON_CD = OTHER`이면 `TRIM(WITHDRAWAL_REASON_CN) IS NOT NULL`. 사유가 `OTHER`가 아니거나 NULL이면 `WITHDRAWAL_REASON_CN` NULL (`IS NULL OR <> OTHER`로 써서 사유 NULL도 막음) (C-132 A)', '`DORMANT_RELEASED_AT >= DORMANT_CONVERTED_AT` (한쪽이 NULL이면 통과, C-136 A)', '상태가 `ACTIVE`, `SUSPENDED`, `WITHDRAWAL_PENDING`이고 `DORMANT_CONVERTED_AT` NOT NULL이면 `DORMANT_RELEASED_AT` NOT NULL (휴면에서 돌아온 회원, C-139 A). 탈퇴·병합은 넣지 않는다(휴면 중 직권·사망 탈퇴는 해제 없이 탈퇴, C-149 A). `DORMANT_CONVERTED_AT`이 NULL이면 통과(휴면 이력 없음)', '상태가 `DORMANT`이면 `DORMANT_NOTICE_PROCESSED_AT IS NOT NULL AND LAST_ACTIVITY_AT IS NOT NULL AND DORMANT_NOTICE_PROCESSED_AT >= LAST_ACTIVITY_AT` (안내 없이, 또는 최근 이용 전의 옛 안내로 휴면 전환하는 것을 막음, C-144 A, C-137 A). 상태 코드가 NOT NULL이고 결과 쪽은 `IS NOT NULL AND`로 써서 NULL로 통과하지 않는다', "상태가 `DORMANT`이면 `DORMANT_CONVERTED_AT IS NOT NULL AND DORMANT_NOTICE_PROCESSED_AT IS NOT NULL AND DORMANT_CONVERTED_AT >= DORMANT_NOTICE_PROCESSED_AT + INTERVAL 30 DAY` (사전 안내 30일 보장, C-148 B, 재확인 A). 30일은 정책값 `DORMANT_ADVANCE_NOTICE`와 같은 값을 적은 것이라 정책값을 30일보다 줄이면 이 CHECK도 함께 고친다(늘리면 그대로 둠). 결과 쪽은 `IS NOT NULL AND`로 써서 NULL로 통과하지 않는다", '상태가 `WITHDRAWN`이 아니면 `ANALYTICS_DATA_DELETION_STATUS_CD` NULL (탈퇴 유예·병합 포함, C-141 A). 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다', '`ANALYTICS_DATA_DELETION_STATUS_CD IS NULL OR ANALYTICS_DATA_DELETION_STATUS_CD = NOT_TRANSFERRED`이면 `ANALYTICS_DATA_DELETION_ATTEMPT_CNT = 0`, `ANALYTICS_DATA_DELETION_REQUESTED_AT`, `ANALYTICS_DATA_DELETION_VERIFIED_AT` NULL (C-141 A). 시도 횟수는 NOT NULL이라 비교가 UNKNOWN이 되지 않는다', '삭제 상태가 `NOT_TRANSFERRED` 또는 `CONFIRMED`이면 `ANALYTICS_IDENTIFIER_VAL` NULL (C-135 A). `PENDING`, `REQUESTED`, `FAILED`이면 `ANALYTICS_IDENTIFIER_VAL` NOT NULL, `ANALYTICS_DATA_DELETION_VERIFIED_AT` NULL, `REQUESTED`이면 `ANALYTICS_DATA_DELETION_REQUESTED_AT` NOT NULL (C-141 A). `CONFIRMED`이면 `ANALYTICS_DATA_DELETION_VERIFIED_AT` NOT NULL, 요청 일시는 필수 아님(최종 실패 뒤 운영자 수동 완료, C-135 A). 삭제 상태가 NULL이면 통과(위 CHECK가 맡음)', '`ANALYTICS_DATA_DELETION_VERIFIED_AT >= ANALYTICS_DATA_DELETION_REQUESTED_AT` (한쪽이 NULL이면 통과, C-141 A)', '상태가 `WITHDRAWN`이면 `EMAIL_HASH`, `MOBILE_PHONE_NUMBER_HASH`, `CI_HASH`는 NULL (`CI_HASH`는 C-100 C). 조건 컬럼인 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다', '상태가 `WITHDRAWN`이 아니면 `REJOIN_CHECK_CI_HASH` NULL (병합 포함, 탈퇴 확정 때만 채움, C-140 A). 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다', '`WITHDRAWAL_REASON_CD = ADMIN_IDENTITY_MISUSE`이면 `REJOIN_CHECK_CI_HASH` NULL (명의도용 피해자의 CI라 재가입 판별에 쓰지 않음, C-150 A). 사유가 NULL이거나 다른 값이면 통과', '상태가 `ACTIVE`, `SUSPENDED`, `WITHDRAWAL_PENDING`이면 `MEMBER_NM`, `BIRTH_DT`, `CI_HASH` NOT NULL. `DORMANT`이면 `BIRTH_DT`, `CI_HASH` NOT NULL (이름은 분리 보관, 27-3). `WITHDRAWN`, `MERGED`는 제약 없음. 조건 컬럼인 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다 (C-101 A)', '`EMAIL_VERIFIED_YN = Y`이면 `EMAIL_VERIFIED_AT` NOT NULL (C-29)', '`MEMBER_TYPE_CD`가 `VIP_MANUAL`이 아니면 `MANUAL_VIP_REASON_CN`, `MANUAL_VIP_END_DT` NULL (C-37)', '`MEMBER_TYPE_CD = VIP_MANUAL`이면 `MANUAL_VIP_END_DT` NOT NULL (C-38), `MANUAL_VIP_REASON_CN` NOT NULL (C-44)', '`MANUAL_GRADE_YN = Y`이면 `MANUAL_GRADE_END_DT` NOT NULL (C-38), `MANUAL_GRADE_REASON_CN` NOT NULL (C-44). '
       '`MANUAL_GRADE_YN = N`이면 두 컬럼 모두 NULL (C-166 A)', '`EMPLOYEE_YN = Y`이면 `EMPLOYEE_VERIFIED_AT`, `EMPLOYEE_REVERIFICATION_DUE_DT`, `EMPLOYEE_COMPANY_EMAIL_HASH` NOT NULL. N이면 `EMPLOYEE_COMPANY_EMAIL_HASH` NULL (C-44)', '`QUALIFICATION_APPROVAL_STATUS_CD = APPROVED`이면 `QUALIFICATION_APPROVER_ADMIN_USER_ID`, `QUALIFICATION_APPROVED_AT`, `QUALIFICATION_END_DT` NOT NULL (C-44). 승인 상태가 NULL(신청한 적 없음)이면 통과', '`QUALIFICATION_APPROVAL_STATUS_CD = REJECTED`이면 `QUALIFICATION_REJECTION_REASON_DESC` NOT NULL (C-44). 승인 상태가 NULL이면 통과', '`QUALIFICATION_APPROVAL_STATUS_CD = REVOKED`이면 `QUALIFICATION_REVOCATION_REASON_DESC` NOT NULL (C-46). 승인 상태가 NULL이면 통과', '`QUALIFICATION_APPLICATION_TYPE_CD`, `QUALIFICATION_APPROVAL_STATUS_CD`, `QUALIFICATION_APPLIED_AT`은 함께 NULL이거나 함께 NOT NULL (C-99)', '`QUALIFICATION_APPLICATION_TYPE_CD`가 `INFLUENCER`가 아니면 `INFLUENCER_SNS_CHANNEL_CD`, `INFLUENCER_SNS_ACCOUNT_URL`, `INFLUENCER_FOLLOWER_CNT` NULL (C-40, 이름 C-91). 신청 유형이 NULL이어도 막는다 (`IS NULL OR <> INFLUENCER`로 쓴다)'],
))

# ---------------------------------------------------------------- MBR_JOIN_ATTRIBUTION (2026-11-23 C-20~C-22)
T.append(dict(
 t='MBR_JOIN_ATTRIBUTION', ko='회원 가입 유입 경로', en='Member Join Attribution',
 desc='회원 1명당 1행. 가입 채널·OS·로그인 수단, 첫 방문과 가입 직전 방문의 UTM, 유입 사이트 도메인 (20, 선행 결정 10-1·12-3). 가입 때 한 번 쓰고 유입 성과 분석에만 읽어서 회원 테이블에서 떼어 냈다 (C-20, 지시 규칙 5 예외).',
 basis='20, 선행 결정 10-1·12-3, 컬럼 검토 C-20~C-22, C-65', pk='`MEMBER_ID` 공유 PK (회원 PK를 그대로 PK 겸 FK로 씀, AUTO_INCREMENT 없음, C-21)', cache='-', delete='물리 삭제 없음. 탈퇴 후에도 통계용으로 회원 행과 함께 유지 (28-1). 개인정보 없음', part='없음', keep='계속 유지 (통계)', ldel=False, pii=False,
 cols=[
 ('MEMBER_ID','회원 ID','Attributed Member Identifier',ID,'N','','PK, FK → `MBR_MEMBER`','회원 PK를 그대로 PK로 쓴다. 회원 1명당 1행이 구조로 보장된다 (C-21). 가입을 완료할 때 회원 행과 같은 트랜잭션에서 만든다.'),
 ('JOIN_CHANNEL_CD','가입 판매 채널 코드','Join Sales Channel Code','VARCHAR(20)','N','','CK (PC/MOBILE_WEB/APP)','선행 결정 10-1. 탈퇴 후에도 통계용으로 유지 (28-1). 2026-11-23 회원 테이블에서 옮김 (C-20).'),
 ('JOIN_LOGIN_TYPE_CD','가입 로그인 수단 유형 코드','Join Login Method Type Code','VARCHAR(20)','N','','CK (값 목록)','가입할 때 쓴 로그인 수단 (이메일, 카카오, 네이버, 구글, 애플). 값은 로그인 수단 코드를 함께 쓴다. 나중에 그 소셜 연결을 해제해도 남는다. 탈퇴 후에도 통계용으로 유지 (28-1, C-65 A).'),
 ('JOIN_AGE_GROUP_CD','가입 당시 연령대 코드','Five-Year Age Group Code at Join','VARCHAR(20)','N','','','가입할 때 본인인증 생년월일로 한 번 계산해 채우고 갱신하지 않는다. 연령대별 가입 분석용이고, 탈퇴 후에도 가입 통계로 남는다 (C-20, C-81). 생년월일이 정정되면(C-18) 정정된 생년월일로 가입 당시 연령대를 다시 계산한다. 현재 연령대가 필요하면 `MBR_MEMBER.BIRTH_DT`로 계산한다. 값은 `SYS_CODE`(연령대 그룹). 예: `AGE_20_24`. [확정 2026-11-23]'),
 ('JOIN_UTM_SOURCE_VAL','가입 직전 방문 UTM 유입 출처','Join Session UTM Source Value','VARCHAR(200)','Y','','','가입한 세션의 UTM (20-2 C).'),
 ('JOIN_UTM_MEDIUM_VAL','가입 직전 방문 UTM 유입 매체','Join Session UTM Medium Value','VARCHAR(200)','Y','','',''),
 ('JOIN_UTM_CAMPAIGN_VAL','가입 직전 방문 UTM 캠페인','Join Session UTM Campaign Value','VARCHAR(200)','Y','','',''),
 ('FIRST_VISIT_UTM_SOURCE_VAL','첫 방문 UTM 유입 출처','First Visit UTM Source Value','VARCHAR(200)','Y','','','쿠키에 저장해 둔 최초 방문 UTM (20-2 C).'),
 ('FIRST_VISIT_UTM_MEDIUM_VAL','첫 방문 UTM 유입 매체','First Visit UTM Medium Value','VARCHAR(200)','Y','','',''),
 ('FIRST_VISIT_UTM_CAMPAIGN_VAL','첫 방문 UTM 캠페인','First Visit UTM Campaign Value','VARCHAR(200)','Y','','',''),
 ('REFERRER_DOMAIN_VAL','가입 유입 사이트 도메인','Join Referrer Domain Value','VARCHAR(255)','Y','','','UTM이 없는 자연 유입의 출처 도메인. 전체 URL은 저장하지 않음 (20-3 B).'),
 ('JOIN_OS_CD','가입 기기 운영체제 코드','Join Device Operating System Code','VARCHAR(20)','Y','','','선행 결정 10-1. 값은 `SYS_CODE`(OS 그룹).'),
 ],
 idx=[], check=[],
))

# ---------------------------------------------------------------- 4 MBR_LOGIN_ACCOUNT
T.append(dict(
 t='MBR_LOGIN_ACCOUNT', ko='회원 로그인 수단 계정 (이메일·소셜)', en='Member Login Method Account (Email and Social)',
 desc='회원 1명이 가진 로그인 수단마다 1행 (1번 B). 이메일 행에만 비밀번호·재설정 토큰·로그인 실패 정보가 있고, 소셜 행에만 제공자 응답 원문·리프레시 토큰이 있다 (3-3, 6-3, 8-1, C-48, C-51). 탈퇴 확정 시 물리 삭제 (28-3). 소셜 행은 제공자 토큰 폐기를 총 3회까지 시도한 뒤 지운다 (C-54). 폐기 대기 중 같은 소셜 계정으로 재가입하면 폐기하지 않고 옛 행만 지운다 (C-69). '
  '계정 병합 때 흡수된 계정의 행을 옮긴다. 이메일 행은 C-176 B로 고른 이메일 쪽을 남기고, 같은 소셜 수단이 둘이면 회원이 고르며(관리자 처리는 최근 로그인한 쪽) 지우는 소셜 행은 제공자 토큰을 폐기한다 (C-179 B).',
 basis='1, 2, 3, 6, 8, 28-3, 29, 30', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='물리 삭제 (회원 소유 목록)', part='없음', keep='-', ldel=False, pii=False,
 cols=[
 ('LOGIN_ACCOUNT_ID','로그인 계정 ID','Login Method Account Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','회원 ID','Owner Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('LOGIN_TYPE_CD','로그인 수단 유형 코드','Login Method Type Code','VARCHAR(20)','N','','CK (값 목록)','이메일, 카카오, 네이버, 구글, 애플 (3-2).'),
 ('EXTERNAL_ACCOUNT_IDENTIFIER_VAL','소셜 계정 식별 값','Social Provider User Identifier Value','VARCHAR(255)','Y','','CK (이메일 행은 NULL, 소셜 행은 필수)','소셜 제공자가 준 사용자 ID. 평문 (25-1에서 암호화 대상 아님). 이메일 행은 회원 테이블의 이메일 해시로 로그인하므로 NULL. (제공자, 사용자 ID) 일반 UK가 소셜 행만 유일을 보장한다. 이메일 행은 이 값이 NULL이라 MySQL UK 검사에서 빠진다 (C-68 A, C-232 A).'),
 ('PROVIDER_PROFILE_JSON_ENC','소셜 프로필 응답 암호문','Social Provider User Profile Response Raw JSON Ciphertext','LONGBLOB','Y','','CK (이메일 행은 NULL)','소셜 제공자 사용자 정보 응답(카카오 `/v2/user/me` 등) JSON 원문을 AES-256-GCM으로 암호화해 저장한다 (C-48 B). 연결할 때와 소셜 로그인할 때마다 덮어쓴다. 원문 길이가 RAW 한도(2000바이트)에 가까워 `_ENC`를 `RAW`로 두는 선행 5-7의 예외로 BLOB을 쓴다 (C-49 A). 제공자에게는 이메일, 닉네임, 프로필 이미지만 요청하므로 원문에도 이 항목만 들어온다 (C-50 A). 실명·생년월일·휴대폰은 여기서 꺼내 쓰지 않고 본인인증 결과를 쓴다. 이메일 행은 NULL. 로그인 계정 행과 함께 물리 삭제된다 (소셜 연결 해제, 탈퇴 확정 28-3). 탈퇴 확정 때 토큰 폐기 재시도로 행이 남아 있는 동안에도 이 값은 즉시 NULL로 바꾼다 (C-54). 휴면 전환 때도 NULL로 바꾸고, 휴면 해제 후 소셜 로그인할 때 다시 받아 채운다 (C-66 A).'),
 ('PROVIDER_REFRESH_TOKEN_ENC','소셜 로그인 제공자 리프레시 토큰 암호문','Social Provider Refresh Token Ciphertext','VARBINARY(541)','Y','','CK (이메일 행은 NULL)','소셜 제공자가 발급한 리프레시 토큰을 AES-256-GCM으로 암호화해 저장한다 (C-51 A). 평문 최대 512바이트. 탈퇴 확정이나 소셜 연결 해제 때 제공자 토큰 폐기(애플 revoke, 네이버·구글 토큰 삭제)에 쓴다. 폐기가 실패하면 총 3회까지 시도한 뒤 결과와 관계없이 행을 지운다 (C-54 B). 연결할 때와 소셜 로그인으로 새 토큰을 받을 때마다 덮어쓴다. 제공자가 리프레시 토큰을 주지 않으면 NULL. 로그인 계정 행과 함께 물리 삭제된다 (28-3). 액세스 토큰은 저장하지 않는다.'),
 ('PASSWORD_HASH','비밀번호 해시','Login Password Hash (Argon2id)','VARCHAR(255)','Y','','CK (이메일 행은 필수, 소셜 행은 NULL)','Argon2id 결과 문자열 (솔트·파라미터 포함). 이메일 행은 NOT NULL이라 비밀번호 없는 이메일 계정이 생기지 않는다 (C-105 A). 탈퇴하면 행째 지우고 휴면에도 남으므로 NULL로 바꿀 정상 경로가 없다. 비밀번호·PIN용 Argon2id 해시라 `_HASH`이지만 `VARCHAR(255)`다 (C-70 A). 새 비밀번호는 정책값 `PASSWORD_MIN_LENGTH`(8자) 이상, `PASSWORD_MIN_CHAR_TYPES`(영문·숫자·특수문자 중 2종류) 이상이고 로그인 이메일과 같으면 앱이 거부한다 (C-294 A).'),
 ('PREVIOUS_PASSWORD_HASH','직전 비밀번호 해시','Previous Login Password Hash','VARCHAR(255)','Y','','','직전 비밀번호 재사용 금지용 (6-2 B).'),
 ('PASSWORD_CHANGED_AT','비밀번호 변경 일시','Login Password Last Changed At',TS,'Y','','',''),
 ('NEXT_PASSWORD_CHANGE_NOTICE_DT','다음 비밀번호 변경 안내일','Next Password Change Recommendation Notice Date','DATE','Y','','','90일 주기 안내, "다음에 하기"면 미룸 (6-1 B).'),
 ('PASSWORD_RESET_TOKEN_HASH','비밀번호 재설정 토큰 해시','Password Reset Link Token Hash','BINARY(32)','Y','','UK, CK (테이블 수준)','토큰 원문은 저장하지 않음. 사용·만료 시 NULL (6-3 C). 메일 링크로 들어온 토큰을 해시로 찾으므로 UK를 건다. NULL은 인덱스에 들어가지 않아 발급된 토큰만 담긴다 (C-106 A).'),
 ('PASSWORD_RESET_TOKEN_EXPIRES_AT','비밀번호 재설정 토큰 만료 일시','Password Reset Token Expires At',TS,'Y','','CK (테이블 수준)','토큰 해시와 함께 채우고 함께 지운다. 만료 일시 없이 토큰만 남아 영원히 유효한 링크가 되는 것을 막는다 (C-106 A). 값은 발급 일시 + 정책값 `PASSWORD_RESET_LINK_VALID_PERIOD`(30분)이고, 다시 요청하면 토큰 해시와 함께 덮어써 이전 링크는 바로 쓸 수 없다 (C-295 A).'),
 ('CONSECUTIVE_LOGIN_FAILURE_CNT','연속 로그인 실패 횟수','Consecutive Password Login Failure Count','INT','N','0','CK (>= 0)','이메일 행만 사용 (8-1 B). 성공하면 0. 비밀번호를 재설정해도 0으로 만든다 (C-296 B).'),
 ('LOGIN_LOCKED_AT','비밀번호 로그인 잠금 일시','Password Login Locked At',TS,'Y','','','본인인증으로만 해제 (30-3 B). 본인인증(목적 `RESET_PASSWORD` 또는 `UNLOCK_LOGIN`)으로 비밀번호를 재설정하면 같은 트랜잭션에서 NULL로 바꾸고, 이메일 재설정 링크로 재설정하면 그대로 둔다 (C-296 B).'),
 ('LAST_LOGIN_AT','수단별 최근 로그인 일시','Last Login At via This Method',TS,'Y','','','수단별 사용 현황. 회원이 마지막으로 쓴 로그인 수단도 이 값이 가장 늦은 행으로 조회한다. 회원 테이블에는 수단 컬럼을 두지 않는다 (C-28).'),
 ],
 idx=['UK `UK_MBR_LOGIN_ACCOUNT_MEMBER_ID_LOGIN_TYPE_CD` (MEMBER_ID, LOGIN_TYPE_CD): 회원당 수단별 1행',
      'UK `UK_MBR_LOGIN_ACCOUNT_LGN_TP_CD_EXT_ACCT_IDNT_VAL` (원래 이름 `UK_MBR_LOGIN_ACCOUNT_LOGIN_TYPE_CD_EXTERNAL_ACCOUNT_IDENTIFIER_VAL`, MY-6 A) (`LOGIN_TYPE_CD`, `EXTERNAL_ACCOUNT_IDENTIFIER_VAL`): 소셜 행만 (제공자, 사용자 ID) 유일. 이메일 행은 외부 계정 ID가 NULL이라 MySQL UK가 중복으로 보지 않는다 (C-68 A, C-232 A로 함수 UK를 일반 UK로)', 'UK `UK_MBR_LOGIN_ACCOUNT_PASSWORD_RESET_TOKEN_HASH` (재설정 링크 조회, C-106 A)', 'IX `IX_MBR_LOGIN_ACCOUNT_MEMBER_ID`'],
 check=['`LOGIN_TYPE_CD = EMAIL`이면 `EXTERNAL_ACCOUNT_IDENTIFIER_VAL` NULL, 아니면 NOT NULL', '`LOGIN_TYPE_CD = EMAIL`이면 `PROVIDER_PROFILE_JSON_ENC` NULL (C-48)', '`LOGIN_TYPE_CD = EMAIL`이면 `PROVIDER_REFRESH_TOKEN_ENC` NULL (C-51)', '비밀번호·토큰·실패 컬럼은 이메일 행에서만 값을 가짐', '`LOGIN_TYPE_CD = EMAIL`이면 `PASSWORD_HASH` NOT NULL (C-105 A). 조건 컬럼이 NOT NULL이라 NULL로 통과하지 않는다', '`PASSWORD_RESET_TOKEN_HASH`와 `PASSWORD_RESET_TOKEN_EXPIRES_AT`은 함께 NULL이거나 함께 NOT NULL (C-106 A)'],
))

# ---------------------------------------------------------------- 5 MBR_REFRESH_TOKEN
T.append(dict(
 t='MBR_REFRESH_TOKEN', ko='회원 기기별 리프레시 토큰 (순환 발급)', en='Member Per-Device Refresh Token (Rotating)',
 desc='로그인 세션(기기)마다 리프레시 토큰을 저장한다 (7-1 B, 7-2 A). 탈퇴를 신청하면 같은 트랜잭션에서 신청한 기기를 뺀 다른 기기의 토큰 계열을 모두 폐기하고(사유 `WITHDRAWAL_REQUESTED`), 재발급 때 회원 상태를 읽어 탈퇴 유예이면 탈퇴 처리 상태 조회·철회 권한만 준다 (C-184 A). 재발급마다 새 행을 만들고 이전 행은 사용 처리하며, 이미 쓴 토큰이 다시 오면 같은 계열을 모두 폐기한다 (7-3 B).',
 basis='7, 선행 결정 9', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='계열 단위로 나눠 DELETE: 계열의 모든 행이 만료되거나 폐기된 뒤 정책값(`REFRESH_TOKEN_FAMILY_RETENTION_PERIOD`, 일)이 지나면 그 계열을 함께 지운다. 계열이 살아 있는 동안 옛 토큰을 모두 기억해 재사용 감지(7-3 B)가 끝까지 된다 (선행 결정 11-5, C-113 A). 탈퇴 시 즉시 삭제 (28-4)', part='없음', keep='계열 전체가 끝난 뒤 정책값 일수 (C-113 A)', ldel=False, pii=False,
 cols=[
 ('REFRESH_TOKEN_ID','리프레시 토큰 고유 식별 번호','Refresh Token Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','토큰 소유 회원 식별 번호','Owner Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('DEVICE_ID','토큰 발급 기기 식별 번호','Issued Device Identifier',ID,'N','','FK → `MBR_DEVICE` (복합 FK: 기기 ID + 회원 ID)','기기별 로그아웃에 쓴다. (`DEVICE_ID`, `MEMBER_ID`)로 기기의 (기기 ID, 회원 ID) UK를 참조해 다른 회원의 기기를 가리키는 토큰을 DB가 막는다 (C-110 A, 기본 배송지 C-47과 같은 방식). ON DELETE는 걸지 않는다. 기기는 남은 토큰 행이 없을 때만 지운다 (C-119 C).'),
 ('REFRESH_TOKEN_HASH','리프레시 토큰 해시','Refresh Token Hash','BINARY(32)','N','','UK','토큰 원문은 저장하지 않음.'),
 ('REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL','리프레시 토큰 계열 식별 값','Token Rotation Family Identifier Value','VARCHAR(36)','N','','','최초 로그인 때 만든 UUID. 재발급 토큰이 같은 값을 이어받는다. 재사용 감지 시 이 값으로 일괄 폐기.'),
 ('REFRESH_TOKEN_ISSUED_AT','리프레시 토큰 발급 일시','Token Issued At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ('REFRESH_TOKEN_EXPIRES_AT','리프레시 토큰 만료 일시','Token Expires At',TS,'N','','','발급 일시 + 정책값 `MEMBER_POLICY.REFRESH_TOKEN_VALID_PERIOD`(14일, C-277 A, C-293 A로 확정).'),
 ('REFRESH_TOKEN_ROTATED_AT','리프레시 토큰 교체 일시','Token Rotated At',TS,'Y','','','새 토큰으로 바뀐 시각. 재발급은 `REFRESH_TOKEN_ROTATED_AT IS NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL AND 만료 전` 조건부 UPDATE로 한 요청만 성공시킨다. 0행일 때 이 값이 정책값(`REFRESH_TOKEN_REUSE_GRACE_PERIOD`, 초) 안이면 동시 요청으로 보고 폐기하지 않은 채 재시도 오류만 돌려주고, 그보다 지났으면 재사용으로 보고 같은 계열을 모두 폐기한다 (7-3 B, C-111 B). 회전 전에는 NULL.'),
 ('REFRESH_TOKEN_REVOKED_AT','리프레시 토큰 폐기 일시','Token Revoked At',TS,'Y','','',''),
 ('REFRESH_TOKEN_REVOCATION_REASON_CD','리프레시 토큰 폐기 사유 코드','Token Revocation Reason Code','VARCHAR(30)','Y','','CK (값 목록)',''),
 ('REFRESH_TOKEN_ISSUED_IP','리프레시 토큰 발급 요청 IP 주소','Token Issued Request IP Address','VARCHAR(45)','Y','','','IPv6까지 45자.'),
 ],
 idx=['UK `UK_MBR_REFRESH_TOKEN_TOKEN_HASH`', 'IX `IX_MBR_REFRESH_TOKEN_TOKEN_FAMILY_IDENTIFIER_VAL` (재사용 감지 일괄 폐기, 계열 단위 정리 배치, C-113 A)', 'IX `IX_MBR_REFRESH_TOKEN_MEMBER_ID`', 'FK `FK_MBR_REFRESH_TOKEN_DEVICE_ID` (`DEVICE_ID`, `MEMBER_ID`) → `MBR_DEVICE` (`DEVICE_ID`, `MEMBER_ID`), ON DELETE 없음. IX `IX_MBR_REFRESH_TOKEN_DEVICE_ID` (`DEVICE_ID`, `MEMBER_ID`): 복합 FK 컬럼 전체 (C-110 A)', 'IX `IX_MBR_REFRESH_TOKEN_TOKEN_EXPIRES_AT` (정리 배치)'],
 check=['`REFRESH_TOKEN_REVOKED_AT`이 있으면 `REFRESH_TOKEN_REVOCATION_REASON_CD` 필수', '`REFRESH_TOKEN_EXPIRES_AT > REFRESH_TOKEN_ISSUED_AT` (두 컬럼 모두 NOT NULL, C-112 A)', '`REFRESH_TOKEN_ROTATED_AT IS NULL OR REFRESH_TOKEN_ROTATED_AT >= REFRESH_TOKEN_ISSUED_AT` (회전 전 NULL은 통과, C-112 A)'],
))

# ---------------------------------------------------------------- 6 MBR_DEVICE
T.append(dict(
 t='MBR_DEVICE', ko='회원 로그인 기기 및 브라우저', en='Member Login Device and Browser',
 desc='앱·PC·모바일 웹으로 로그인한 기기마다 1행 (9-1 B, 9-2 B). 앱 푸시 토큰, OS 알림 허용 여부, 앱 생체 인증 공개 키를 담는다.',
 basis='9, 41-3, 선행 결정 10', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='물리 삭제 (회원 소유 목록). 오래 접속하지 않은 웹 행은 남은 토큰 행이 없을 때만 배치로 지운다. 토큰은 C-113 A 배치가 먼저 지운다. 탈퇴 때는 토큰을 먼저 지우고 기기를 지운다 (28-4, C-119 C)', part='없음', keep='-', ldel=False, pii=False,
 cols=[
 ('DEVICE_ID','회원 기기 고유 식별 번호','Member Device Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','기기 소유 회원 식별 번호','Owner Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('DEVICE_IDENTIFIER_VAL','기기·브라우저 식별 값','Device or Browser Identifier Value','VARCHAR(100)','N','','UK (회원별)','앱 설치 ID 또는 브라우저 쿠키 ID.'),
 ('SALES_CHANNEL_CD','기기 판매 채널 코드','Device Sales Channel Code','VARCHAR(20)','N','','CK (PC/MOBILE_WEB/APP)',''),
 ('OS_CD','기기 운영체제 코드','Device Operating System Code','VARCHAR(20)','Y','','','`SYS_CODE`(OS 그룹).'),
 ('OS_VER','기기 운영체제 버전','Device Operating System Version','VARCHAR(30)','Y','','',''),
 ('APP_VER','설치된 앱 버전','Installed App Version','VARCHAR(30)','Y','','','앱 행만. 최소 버전 안내는 `SYS_APP_VERSION`과 비교.'),
 ('PUSH_TOKEN_VAL','앱 푸시 토큰','App Push Delivery Token','VARCHAR(500)','Y','','','앱 행만. 웹 행은 NULL. 평문 (25-1에서 암호화 대상 아님). 푸시 업체가 토큰 만료·등록 해제로 실패를 돌려주면 알림 결과 반영 트랜잭션이 이 값이 실패한 발송 때 토큰과 같을 때만 NULL로 바꾼다. 기기 행과 로그인은 그대로 두고, 앱이 새 토큰을 보내면 다시 채운다 (C-263 A, 알림 NT-16 A).'),
 yn('OS_NOTIFICATION_ALLOWED_YN','OS 알림 허용 여부','OS Notification Allowed Flag','N','실제 발송 가능 여부. 법적 광고 동의는 `MBR_CONSENT` (9-3 C, 법률 L9 후속 3).'),
 yn('BIOMETRIC_REGISTERED_YN','앱 생체 인증 등록 여부','App Biometric Authentication Registered Flag','N','41-3 B.'),
 ('BIOMETRIC_PUBLIC_KEY_VAL','생체 인증 공개 키','App Biometric Device Public Key','VARCHAR(2000)','Y','','','결제 승인 요청 서명 검증용. 생체 정보 자체는 저장하지 않음.'),
 ('BIOMETRIC_REGISTERED_AT','앱 생체 인증 등록 일시','App Biometric Registered At',TS,'Y','','',''),
 ('LAST_ACCESSED_AT','기기 최근 접속 일시','Device Last Accessed At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ],
 idx=['UK `UK_MBR_DEVICE_MEMBER_ID_DEVICE_IDENTIFIER_VAL`', 'UK `UK_MBR_DEVICE_DEVICE_ID_MEMBER_ID` (`DEVICE_ID`, `MEMBER_ID`): 리프레시 토큰 복합 FK의 참조 대상 (C-110 A)', 'IX `IX_MBR_DEVICE_LAST_ACCESSED_AT` (정리 배치)'],
 check=['`BIOMETRIC_REGISTERED_YN = Y`이면 공개 키 필수'],
))

# ---------------------------------------------------------------- 7-2 MBR_SOCIAL_LOGIN_LOG
T.append(dict(
 t='MBR_SOCIAL_LOGIN_LOG', ko='소셜 로그인 연결·해제·실패 로그', en='Social Login Link, Unlink and Failure Log',
 desc='소셜 계정 연결, 연결 해제, 제공자 토큰 폐기와 소셜 로그인 실패를 기록한다 (C-52 B). 토큰 폐기 재시도 횟수는 이 로그의 실패 행 수로 센다 (C-54 B). 성공한 일반 로그인은 기록하지 않는다 (8-2 C, 애플리케이션 로그). 연결 분쟁과 토큰 폐기 실패 추적용.',
 basis='컬럼 검토 C-51~C-54, 선행 결정 6-5, 28-15', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='로그: 파티션 제거', part='월 단위 INTERVAL 파티션 (발생 일시)', keep='1년 (본인인증 로그와 같음, C-53 A)', ldel=False, pii=False,
 cols=[
 ('SOCIAL_LOGIN_LOG_ID','소셜 로그인 로그 고유 식별 번호','Social Login Log Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','회원 ID','Target Member Identifier',ID,'Y','','FK → `MBR_MEMBER`','가입 전 소셜 로그인 실패처럼 회원을 특정할 수 없으면 NULL.'),
 ('LOGIN_TYPE_CD','소셜 로그인 제공자 유형 코드','Social Login Provider Type Code','VARCHAR(20)','N','','CK (EMAIL 제외)','카카오, 네이버, 구글, 애플. 이메일은 이 로그 대상이 아니다.'),
 ('EXTERNAL_ACCOUNT_IDENTIFIER_VAL','소셜 계정 식별 값','Social Provider User Identifier Value','VARCHAR(255)','Y','','','제공자가 준 사용자 ID. 로그인 계정 행이 지워진 뒤에도 어느 소셜 계정이었는지 추적한다. 제공자 응답 전에 실패하면 NULL.'),
 ('SOCIAL_ACCOUNT_EVENT_TYPE_CD','소셜 계정 이벤트 유형 코드','Social Login Event Type Code','VARCHAR(20)','N','','CK (값 목록)','연결, 연결 해제, 제공자 토큰 폐기, 로그인, 제공자 토큰 폐기 취소(C-69). 로그인은 실패만 기록한다 (CHECK).'),
 ('SOCIAL_ACCOUNT_EVENT_RESULT_CD','소셜 계정 이벤트 결과 코드','Social Login Event Result Code','VARCHAR(20)','N','','CK (값 목록)','성공, 실패.'),
 ('PROVIDER_ERROR_RAW_VAL','제공자 원래 오류 코드','Provider Error Code','VARCHAR(100)','Y','','','실패 때 제공자가 준 오류 코드 (예: 카카오 `-401`, 애플 `invalid_grant`).'),
 ('FAILURE_REASON_CN','실패 사유','Failure Reason Description','VARCHAR(167)','Y','','','제공자 메시지나 우리 쪽 실패 사유. 개인정보는 넣지 않는다.'),
 ('OCCURRED_AT','이벤트 발생 일시','Event Occurred At',TS,'N','CURRENT_TIMESTAMP(6)','','파티션 키.'),
 ('REQUEST_IP','요청 IP 주소','Request IP Address','VARCHAR(45)','Y','','','회원 요청이면 회원 IP. 탈퇴 배치의 토큰 폐기처럼 서버가 요청하면 NULL.'),
 ],
 idx=['IX `IX_MBR_SOCIAL_LOGIN_LOG_MEMBER_ID`', 'IX `IX_MBR_SOCIAL_LOGIN_LOG_EXTERNAL_ACCOUNT_IDENTIFIER_VAL` (`LOGIN_TYPE_CD` 포함 복합)'],
 check=['`LOGIN_TYPE_CD`는 `EMAIL`이 아님', '`SOCIAL_ACCOUNT_EVENT_TYPE_CD = LOGIN`이면 `SOCIAL_ACCOUNT_EVENT_RESULT_CD = FAILED` (성공한 로그인은 기록하지 않음)', '결과가 `FAILED`이면 `PROVIDER_ERROR_RAW_VAL`와 `FAILURE_REASON_CN` 중 하나 이상 NOT NULL'],
))

# ---------------------------------------------------------------- 7 MBR_IDENTITY_VERIFICATION_LOG
T.append(dict(
 t='MBR_IDENTITY_VERIFICATION_LOG', ko='본인인증 외부 연동 로그', en='Identity Verification External Interface Log',
 desc='휴대폰 본인확인·간편인증 업체와 주고받은 요청·결과 (선행 결정 6-5, 13-2). 가입 전 요청도 있어 회원 ID는 비어 있을 수 있다.',
 basis='선행 결정 6-5, 13-2, 28-15', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='로그: 파티션 제거', part='월 단위 INTERVAL 파티션 (요청 일시)', keep='1년 (28-15)', ldel=False, pii=False,
 cols=[
 ('EXTERNAL_IDENTITY_LOG_ID','본인인증 로그 고유 식별 번호','Identity Verification Log Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','본인인증 대상 회원 식별 번호','Target Member Identifier',ID,'Y','','FK → `MBR_MEMBER`','가입 전·비회원 요청은 NULL. 가입 인증 결과를 쓸 때 사용 일시와 함께 조건부 UPDATE로 가입한 회원 ID를 채운다 (`COALESCE(MEMBER_ID, :member_id)`, C-107 A). '
   '로그인한 회원이 요청하는 목적(본인 정보 변경, 결제 비밀번호 잠금 해제, 법정대리인 동의)은 요청 때 채우고 소비 조건에 `MEMBER_ID = :회원`을 넣는다. 계정을 모르고 시작하는 목적(아이디 찾기, 비밀번호 재설정, 로그인 잠금 해제, 휴면 해제, 소셜 계정 복구)은 결과 CI 해시로 찾은 회원에게만 쓰고 소비할 때 그 회원 ID를 채운다 (C-182 A).'),
 ('VERIFICATION_PURPOSE_CD','본인인증 목적 코드','Verification Purpose Code','VARCHAR(30)','N','','CK (값 목록)','본인인증을 요청한 목적. 휴대폰 번호 변경·개명으로 본인 정보를 갱신하는 인증은 `UPDATE_IDENTITY_INFO` (C-14).'),
 ('VERIFICATION_METHOD_CD','본인인증 수단 코드','Verification Method Code','VARCHAR(30)','N','','CK (값 목록)','휴대폰 본인확인, 간편인증 (13-2 B).'),
 ('EXTERNAL_VENDOR_ID','본인인증 업체 ID','Verification Vendor Identifier',ID,'N','','FK → `SYS_EXTERNAL_VENDOR`','외부 업체 마스터는 시스템 정의서 (SY-20 A, C-256 A).'),
 ('VENDOR_TRANSACTION_NO','본인인증 업체 거래 번호','Vendor Transaction Number','VARCHAR(100)','Y','','','업체 대사용.'),
 ('VERIFICATION_RESULT_CD','본인인증 결과 코드','Verification Result Code','VARCHAR(20)','N',"'REQUESTED'",'CK (값 목록)',''),
 ('FAILURE_REASON_CN','본인인증 실패 사유','Verification Failure Reason Description','VARCHAR(167)','Y','','','업체가 준 실패 코드와 메시지. 개인정보는 마스킹.'),
 ('CI_HASH','본인인증 CI 해시','Verified Connecting Information Hash','BINARY(32)','Y','','CK (테이블 수준)','성공 시 CI의 HMAC (회원 `CI_HASH`와 같은 CI 전용 키, C-25). 가입 중복 검사와 회원 대조에 쓴다. 성공이면 필수, 그 밖의 결과면 NULL (C-109 A).'),
 ('REQUESTED_AT','본인인증 요청 일시','Verification Requested At',TS,'N','CURRENT_TIMESTAMP(6)','','파티션 키.'),
 ('VERIFICATION_COMPLETED_AT','본인인증 완료 일시','Verification Completed At',TS,'Y','','CK (테이블 수준)','성공·실패·고객 취소면 필수, 요청이면 NULL (C-109 A). 결과 유효 시간은 이 값 + 정책값으로 판정하므로 만료 일시 컬럼은 두지 않는다 (C-108 A).'),
 ('VERIFICATION_RESULT_USED_AT','본인인증 결과 사용 일시','Verification Result Used At',TS,'Y','','CK (테이블 수준)','성공 결과를 가입·비밀번호 재설정·잠금 해제 등에 쓴 시각. 결과를 쓰는 트랜잭션에서 결과 `SUCCESS`, `VERIFICATION_RESULT_USED_AT IS NULL`, `VERIFICATION_COMPLETED_AT >= CURRENT_TIMESTAMP(6) - 정책값`(`IDENTITY_VERIFICATION_RESULT_VALID_PERIOD`, 분) 조건으로 UPDATE하고, 0행이면 재사용이나 만료로 거부한다. 가입이 롤백되면 사용 처리도 함께 롤백된다 (C-107 A, C-108 A). 쓰지 않은 결과는 NULL. '
   '소비 조건에는 `VERIFICATION_PURPOSE_CD = :이 기능의 목적`과 대상 회원 조건(회원 ID 설명)도 넣어, 다른 기능·다른 회원에게 쓸 수 없게 한다 (C-182 A). 가입은 인증을 끝낸 서버가 로그 ID를 서명·암호화한 가입 진행 쿠키(HttpOnly, 수명은 유효 시간)로만 화면에 넘기고, 가입 때 그 쿠키의 ID로 `목적 = JOIN AND MEMBER_ID IS NULL` 조건을 더해 소비한다 (C-183 A). 비회원 주문 두 목적의 소비 조건은 주문 도메인이 정한다.'),
 ('REQUEST_IP','본인인증 요청 IP 주소','Verification Request IP Address','VARCHAR(45)','Y','','',''),
 ],
 idx=['IX `IX_MBR_IDENTITY_VERIFICATION_LOG_MEMBER_ID`', 'IX `IX_MBR_IDENTITY_VERIFICATION_LOG_VENDOR_TRANSACTION_NO`'],
 check=['`VERIFICATION_RESULT_CD = SUCCESS`이면 `CI_HASH`, `VERIFICATION_COMPLETED_AT` NOT NULL (C-109 A)', '`VERIFICATION_RESULT_CD`가 `FAILED`, `CANCELED`이면 `VERIFICATION_COMPLETED_AT` NOT NULL, `CI_HASH` NULL (C-109 A)', '`VERIFICATION_RESULT_CD = REQUESTED`이면 `CI_HASH`, `VERIFICATION_COMPLETED_AT` NULL (C-109 A). 위 세 CHECK의 조건 컬럼인 결과 코드는 NOT NULL이라 NULL로 통과하지 않는다', '`VERIFICATION_RESULT_USED_AT` NOT NULL이면 `VERIFICATION_RESULT_CD = SUCCESS` (C-107 A). `VERIFICATION_RESULT_USED_AT`이 NULL이면 통과'],
))

# ---------------------------------------------------------------- 8 MBR_MEMBER_GRADE_CHANGE_HIST
T.append(dict(
 t='MBR_MEMBER_GRADE_CHANGE_HIST', ko='회원 등급 변경 이력 (산정 근거 포함)', en='Member Grade Change History with Evaluation Basis',
 desc='회원 등급이 바뀔 때마다 1행. 산정 월, 이전·신규 등급, 산정 금액, 변경 사유를 남긴다 (35-5 C). 대량 도메인이라 전용 이력 테이블 (선행 결정 6).',
 basis='14, 35-5, C-165, C-167', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete=('이력: 수정하지 않음. 변경 일시가 3년 지난 행은 매일 배치(Event Scheduler 저장 프로시저)가 나눠 DELETE하고(선행 결정 11-5, C-235 B), '
        '탈퇴가 확정되면 그 회원의 행을 즉시 물리 삭제한다 (C-167 B, 28-4 보완)'), part='없음 (C-235 B: 파티션을 두면 회원·등급 FK 3개를 걸 수 없어, 건수가 적은 이 이력은 파티션 없이 FK를 지킨다)', keep='변경 일시 기준 3년 (C-167 B, 기간은 제안 값으로 고름)', ldel=False, pii=False,
 cols=[
 ('MEMBER_GRADE_CHANGE_HIST_ID','등급 변경 이력 ID','Member Grade Change History Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','회원 ID','Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('EVALUATION_YM','등급 산정 연월','Grade Evaluation Year Month','VARCHAR(6)','Y','','CK (`YYYYMM`)','월 배치 산정분. 수동·병합 변경은 NULL.'),
 ('BEFORE_GRADE_ID','변경 전 등급 기준 ID','Previous Grade Version Identifier',ID,'Y','','FK → `MBR_GRADE`','가입 때 첫 등급은 NULL.'),
 ('AFTER_GRADE_ID','변경 후 등급 기준 ID','New Grade Version Identifier',ID,'N','','FK → `MBR_GRADE`',''),
 ('EVALUATED_PURCHASE_CONFIRMED_AMT','등급 산정 구매 확정 금액','Evaluated Purchase Confirmed Amount (KRW)','DECIMAL(15,0)','Y','','','배치 산정 때의 최근 12개월 금액.'),
 ('CHANGE_REASON_CD','등급 변경 사유 코드','Grade Change Reason Code','VARCHAR(30)','N','','CK (값 목록)',''),
 ('CHANGED_AT','등급 변경 일시','Grade Changed At',TS,'N','CURRENT_TIMESTAMP(6)','IX','보유 기간(3년) 삭제 배치의 조건 (C-235 B).'),
 ('CHANGE_MEMO_CN','등급 변경 메모','Grade Change Memo','VARCHAR(167)','Y','','','수동 지정 사유와 만료일, 조기 종료 사유 등. 수동 등급이 끝나면 회원 행의 지정 사유·만료일은 NULL이 되므로 지난 지정 내용은 이 메모로 본다 (C-166 A).'),
 ],
 idx=['IX `IX_MBR_MEMBER_GRADE_CHANGE_HIST_MEMBER_ID`', 'IX `IX_MBR_MEMBER_GRADE_CHANGE_HIST_CHANGED_AT` (3년 지난 행 삭제 배치, C-235 B)',
      'IX `IX_MBR_MEMBER_GRADE_CHANGE_HIST_BEFORE_GRADE_ID` (`BEFORE_GRADE_ID`, FK 인덱스, C-246 A)', 'IX `IX_MBR_MEMBER_GRADE_CHANGE_HIST_AFTER_GRADE_ID` (`AFTER_GRADE_ID`, FK 인덱스, C-246 A)'], check=[],
))

# ---------------------------------------------------------------- 9 MBR_MEMBER_TAG
T.append(dict(
 t='MBR_MEMBER_TAG', ko='회원과 마케팅 태그 연결', en='Member to Marketing Tag Mapping',
 desc='회원에게 붙인 마케팅 태그. 단순 연결이라 복합 PK (선행 결정 1).',
 basis='11-1 보충 B, 11-5 B', pk='복합 PK (MEMBER_ID, TAG_ID)', cache='-', delete='물리 삭제 (단순 매핑). 탈퇴 시 즉시 (28-4)', part='없음', keep='-', ldel=False, pii=False,
 cols=[
 ('MEMBER_ID','태그가 붙은 회원 식별 번호','Tagged Member Identifier',ID,'N','','PK, FK → `MBR_MEMBER`',''),
 ('TAG_ID','회원에게 붙인 태그 식별 번호','Assigned Tag Identifier',ID,'N','','PK, FK → `MBR_TAG`',''),
 ],
 idx=['IX `IX_MBR_MEMBER_TAG_TAG_ID` (태그별 회원 추출)'], check=[],
))

# ---------------------------------------------------------------- 10
T.append(dict(
 t='MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT', ko='임직원 연도별 할인 한도 및 사용액', en='Employee Annual Discount Limit and Usage',
 desc='임직원 회원의 연도별 할인 한도와 사용액 (11-4 C). 연도마다 1행. 계정 병합 때 흡수된 계정의 같은 연도 사용액을 남는 계정 행에 더해 한도를 두 번 쓰지 못하게 한다 (C-180 B).',
 basis='11-4', pk='대리 PK `AUTO_INCREMENT` + UK', cache='-', delete='탈퇴해도 지우지 않는다. 할인 연도 말일 + 10년이 지난 다음 날 일 배치가 지운다(그 해 주문이 모두 지워진 뒤라 주문 쪽 FK에 걸리지 않음, C-243 A)', part='없음', keep='할인 연도 말일 + 10년 (주문 보존 28-9와 맞춤, C-243 A). 회원 ID·연도·금액만 있어 개인을 알아볼 값이 없다', ldel=False, pii=False,
 cols=[
 ('EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID','임직원 연도별 할인 한도 고유 식별 번호','Employee Annual Discount Limit Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','임직원 회원 식별 번호','Employee Member Identifier',ID,'N','','FK → `MBR_MEMBER`, UK1',''),
 ('DISCOUNT_YEAR_VAL','할인 한도 적용 연도','Discount Limit Year','INT','N','','UK1, CK (2020~2100)',''),
 ('ANNUAL_DISCOUNT_LIMIT_AMT','연간 임직원 할인 한도 금액 (원화)','Annual Employee Discount Limit Amount (KRW)','DECIMAL(15,0)','N','','CK (>= 0)',''),
 ('USED_DISCOUNT_AMT','연간 임직원 할인 사용 금액 (원화)','Used Employee Discount Amount (KRW)','DECIMAL(15,0)','N','0','CK (0 ~ 한도)','주문 때 더하고 취소·반품 때 뺀다. 상세 근거는 주문 상품 할인 배분 테이블 (15-5).'),
 ],
 idx=['UK `UK_MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_MBR_ID_DSCNT_YR_VAL` (원래 이름 `UK_MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_MEMBER_ID_DISCOUNT_YEAR_VAL`, MY-6 A)'], check=['`USED_DISCOUNT_AMT <= ANNUAL_DISCOUNT_LIMIT_AMT`'],
))

# ---------------------------------------------------------------- 11 MBR_SANCTION
T.append(dict(
 t='MBR_SANCTION', ko='회원 기능별 제재', en='Member Function-Level Sanction',
 desc='제재 1건마다 1행 (12-1 C). 현재 유효한 제재는 회원 자격·실적 테이블(`MBR_MEMBER_ELIGIBILITY`)의 Y/N 캐시에 반영한다 (12번 보충 B, C-168 C). 연속 결제 실패 자동 제한은 생성자 유형 `SYSTEM`으로 기록 (46-2).',
 basis='12, 46-2', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='이력: 제재 종료(종료 일시와 해제 일시 중 이른 시각) + 3년이 지나면 일 배치가 지운다. 탈퇴 확정 때는 행을 남기고 `SANCTION_MEMO_DESC`·`RELEASE_REASON_DESC`만 NULL로 바꾼다 (C-245 A)', part='없음', keep='제재 종료 + 3년 (관리자 작업 로그 3년 28-14와 맞춤, 탈퇴해도 같은 기한, C-245 A)', ldel=False, pii=False,
 cols=[
 ('SANCTION_ID','회원 제재 고유 식별 번호','Member Sanction Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','제재 대상 회원 식별 번호','Sanctioned Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('RESTRICTION_TYPE_CD','제재 제한 기능 유형 코드','Restricted Function Type Code','VARCHAR(30)','N','','CK (값 목록)','12-2: 주문, 쿠폰·적립금, 리뷰, 결제, 문의 + 전체 정지(`ACCOUNT_SUSPENSION`). 전체 정지 행이 유효하면 회원 상태를 `SUSPENDED`로 둔다 (12-2 변경).'),
 ('SANCTION_START_AT','제재 시작 일시','Sanction Start At',TS,'N','','',''),
 ('SANCTION_END_AT','제재 종료 예정 일시','Sanction Scheduled End At',TS,'Y','','CK (>= 시작)','NULL이면 무기한.'),
 ('SANCTION_REASON_CD','제재 사유 코드','Sanction Reason Code','VARCHAR(30)','N','','','`SYS_CODE`(제재 사유 그룹). 예: 반품 남용, 결제 연속 실패, 부정 사용.'),
 ('SANCTION_MEMO_DESC','제재 처리 메모','Sanction Processing Memo','VARCHAR(334)','Y','','','관리자가 자유롭게 쓰는 칸이라 개인정보가 들 수 있어 탈퇴 확정 때 NULL로 바꾼다 (C-245 A).'),
 ('RELEASED_AT','제재 조기 해제 일시','Sanction Early Release At',TS,'Y','','','종료 예정 전에 관리자가 해제한 시각.'),
 ('RELEASED_BY_TYPE_CD','제재 조기 해제 행위자 유형 코드','Sanction Early Release Actor Type Code','VARCHAR(20)','Y','','CK (행위자 유형 6개)','조기 해제한 주체의 유형 (선행 결정 8). 보통 `ADMIN`. `RELEASED_AT`과 함께 채운다. 해제 뒤 행을 다시 수정해도 `UPDATED_BY`와 달리 바뀌지 않는다.'),
 ('RELEASED_BY','제재 조기 해제 행위자 식별자','Sanction Early Release Actor Identifier','VARCHAR(100)','Y','','','조기 해제한 관리자 ID 등 (선행 결정 8). 정지를 건 사람은 `CREATED_BY`.'),
 ('RELEASE_REASON_DESC','제재 조기 해제 사유','Sanction Early Release Reason','VARCHAR(167)','Y','','','자유 입력 칸이라 탈퇴 확정 때 NULL로 바꾼다 (C-245 A).'),
 ],
 idx=['IX `IX_MBR_SANCTION_MEMBER_ID_SANCTION_END_AT`', 'IX `IX_MBR_SANCTION_SANCTION_END_AT` (종료 캐시 갱신 배치)'], check=['`RELEASED_AT`이 있으면 `RELEASE_REASON_DESC` 필수', '`RELEASED_AT`, `RELEASED_BY_TYPE_CD`, `RELEASED_BY`는 모두 채우거나 모두 NULL [확정 2026-11-22]'],
))

# ---------------------------------------------------------------- 12 MBR_CONSENT (법률 L9 후속 3, 2026-12-02 C-198 A로 동의 이력을 합침)
T.append(dict(
 t='MBR_CONSENT', ko='회원 약관·개인정보·광고 동의 및 변경 기록', en='Member Consent and Change Record',
 desc=('회원이 한 항목에 동의·거부·철회·재확인할 때마다 1행을 쌓고, 회원 × 항목마다 지금 적용되는 행 하나만 `CURRENT_YN` = Y로 둔다 (C-198 A). '
       '가입할 때 12개 항목 행을 모두 만든다(모두 현재 행). 바꿀 때는 회원 행을 `SELECT … FOR UPDATE`로 잠근 뒤 현재 행을 다시 읽고, 같은 트랜잭션에서 이전 현재 행을 N으로 바꾸고 새 행을 Y로 넣는다 (C-203 A). '
       '2026-12-02 이전에는 현재 상태(이 테이블)와 동의 이력 `MBR_CONSENT_HIST`의 두 테이블이었다 (17-1 변경, 17-2 B, 법률 L9 후속 3 C).'),
 basis='17-1 변경, 17-2, 28-13, 법률 L9 후속 3, 컬럼 검토 C-198~C-204', pk='대리 PK `AUTO_INCREMENT` + 현재 행 함수 UK', cache='-',
 delete=('탈퇴 확정 때 모든 행의 현재 표시를 N으로 바꾸고 `LAST_NOTICE_SENT_AT`과 `REQUEST_IP`를 NULL로 바꾼다(새 행은 넣지 않음, C-200 A). '
         '파기 작업 `MBR_PII_PURGE`(매일 03:30)의 단계가 탈퇴 확정 + 5년이 지난 회원의 행을 회원 단위로 나눠 DELETE한다 (C-305 C). IX (`MEMBER_ID`, `CONSENT_ITEM_CD`)를 쓴다 (28-13 C, 선행 결정 11-5, C-118 A)'),
 part='없음 (회원마다 기한이 달라 파티션 제거 대상이 아님, C-118 A)', keep='탈퇴 후 5년. 요청 IP는 탈퇴 확정 시 NULL (법률 L4)', ldel=False, pii=False,
 cols=[
 ('CONSENT_ID','동의 기록 ID','Member Consent Record Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','회원 ID','Consenting Member Identifier',ID,'N','','FK → `MBR_MEMBER`, 함수 UK, IX',''),
 ('CONSENT_ITEM_CD','동의 항목 코드','Consent Item Code','VARCHAR(40)','N','','CK (값 목록), 함수 UK, IX','17-3의 12개 항목: 필수 동의 1, 고지 확인 1, 통지 설정 1, 선택 동의 9 (법률 L7-1, L9-1, L9 후속).'),
 yn('CURRENT_YN','현재 적용 여부','Current Applied Row Flag','Y','Y = 회원 × 항목에서 지금 적용되는 행(회원 × 항목마다 최대 1행, 함수 UK). 새 행은 Y로 넣고, 같은 트랜잭션에서 이전 현재 행을 N으로 바꾼다. 탈퇴 확정 때 모두 N (C-198 A, C-200 A).'),
 ('AGREED_YN','동의 여부','Agreed Flag (Y Agree, N Refuse or Withdraw)',YN,'N','','CK (Y/N), CK (테이블 수준)','동의하지 않은 선택 항목은 N. 가입 화면에서 체크하지 않은 광고 수신 항목의 N도 거부 의사 표시로 보고 처리 결과를 통지한다 (C-116 A). 이용약관·수집·이용 고지 행은 항상 Y(고지 확인은 철회 대상 아님, 법률 L9-1). 이용·제공 내역 통지 행은 Y = 통지 받음(가입 때 기본값), N = 거부 (개인정보 보호법 20조의2, 시행령 15조의3 2항 1호, 법률 L9 후속).'),
 ('TERMS_VER','동의·확인 문서 버전','Agreed Terms or Notice Version','VARCHAR(20)','Y','','CK (테이블 수준)','이용약관·수집·이용 고지 행은 언제나 필수. 개인정보 동의 5개(마케팅 목적 수집·이용, 체형 정보, 맞춤형 광고 제3자 제공, 행동 분석 국외 이전, 환불 계좌 보관)는 Y일 때 필수다. 동의할 때 보여 준 문구(항목·목적·보유 기간)의 버전이 증빙이 되고, 5년 남는 증빙이다 (개인정보 보호법 15조 2항, 17조 2항, 28-13, C-117 A). 광고 수신 4개와 통지 설정은 버전을 두지 않아도 된다. 문서가 바뀌어 다시 동의·확인하면 새 행 (17-1 C, 법률 L9-1). '
  '버전은 고객 지원 법정 문서 `CLM_POLICY_DOCUMENT`(2차)의 (문서 종류, 동의 항목, 버전)을 값 참조한다(FK 없음): 이용약관 → `TERMS_OF_SERVICE`, 고지 확인 → `PRIVACY_NOTICE`, 선택 동의 5개 → `CONSENT_NOTICE` + 같은 항목. 2차부터 매일 검증이 없는 버전을 세고, 1차 동안 쌓인 버전은 2차를 열 때 문서 행을 먼저 시드한다 (고객센터 CL-78 A, C-284 A). '
  '1차 값은 가입 트랜잭션이 백엔드 설정값의 문서별 지금 버전(형식 `YYYY-MM-DD` 시행일)을 복사하고, 요청 본문의 버전은 쓰지 않는다 (C-299 A, 고객센터 CL-103 A).'),
 ('CONSENT_CHANGED_AT','동의 의사 표시 일시','Consent Changed At',TS,'N','CURRENT_TIMESTAMP(6)','','이 행의 의사 표시 시각. 현재 행의 값이 그 항목의 최종 변경 일시이고, 광고 수신 4개 항목의 2년 재확인 기한은 현재 행의 이 값으로 계산한다 (정보통신망법 50조 8항).'),
 ('CONSENT_PATH_CD','동의 경로 코드','Consent Path Code','VARCHAR(30)','N','','CK (값 목록)','가입, 마이페이지, 이벤트, 2년 재확인, 결제수단·계좌 등록, 관리자 대리, 탈퇴 처리, 계정 병합(C-178 C), 수신거부 링크(C-268 A, 2차). 탈퇴 처리 값은 C-200 A로 탈퇴 확정 때 행을 넣지 않아 지금 쓰는 곳이 없다.'),
 ('SALES_CHANNEL_CD','판매 채널 코드','Consent Sales Channel Code','VARCHAR(20)','Y','','CK (PC/MOBILE_WEB/APP)',''),
 ('REQUEST_IP','동의 요청 IP 주소','Consent Request IP Address','VARCHAR(45)','Y','','','증빙용. 탈퇴 확정 시 모든 행을 NULL로 바꾸고, 동의·철회 사실은 5년 유지한다 (법률 L4, C-200 A).'),
 ('RESULT_NOTICE_SENT_AT','광고 동의 처리 결과 통지 일시','Advertising Consent Result Notice Sent At',TS,'Y','','CK (테이블 수준)','광고 수신 항목 행만 채운다. 의사 표시일부터 14일 안에 전송자, 동의·거부·철회 사실과 날짜, 처리 결과를 알리고 이 행에 발송 시각을 기록한다. 일 배치가 14일 안 미발송 행을 현재 표시와 관계없이 찾는다(통지 전에 다시 바뀌어 과거 행이 된 건도 통지, C-198 A) (법률 L9-2, 정보통신망법 50조 7항, 시행령 62조의2). 가입 때 체크하지 않은 광고 항목(N)도 거부 의사 표시로 보고 통지한다. 가입 직후 4개 항목의 처리 결과를 한 메시지로 보내고 4행 모두에 같은 시각을 쓴다 (C-116 A).'
  ' 발송 시각은 알림 결과 반영이 결과 확정 트랜잭션에서 쓰는 도달 시각(도달 결과가 없으면 업체 접수 시각)이고, 실패로 끝나면 채우지 않는다 (C-265 A, 알림 NT-19 A). 가입 4개든 마이페이지든 저장 한 번에 통지 1건이고, 그 저장에서 바뀐 광고 행은 의사 표시 일시(`CONSENT_CHANGED_AT`)가 모두 같다 (C-301 A). '
  '통지 요청의 템플릿 변수 JSON에 담은 동의 행 ID 목록과 의사 표시 일시를 넣고, 발송 키는 `{알림 종류}:{대표 동의 행 ID}`(목록에서 가장 작은 ID)다. 결과 반영은 목록의 모든 행에 같은 시각을 쓴다 (알림 NT-62 A).'
  ' 알림의 14일 감시가 이 일시로 기한을 보고, 이 값이 빈 행을 직접 찾는다 (C-267 A, 알림 NT-36 A, 배치 BT-69 A).'),
 ('LAST_NOTICE_SENT_AT','최근 안내·통지 발송 일시','Notice Last Sent At',TS,'Y','','CK (테이블 수준)','현재 행에만 둔다. 현재 행이 바뀌면 이전 값을 새 현재 행으로 옮기고 이전 행은 NULL로 바꾼다 (C-201 A). 이용·제공 내역 통지 행: 연 1회 통지 발송 시각. 거부하지 않았고 이 값이 1년이 지난 현재 행을 배치가 통지 대상으로 뽑는다 (법률 L9 후속, 시행령 15조의3). 광고 수신 4개 행: 2년 재확인 안내 발송 시각. 채널별 기한 중 가장 이른 기한 전에 한 번에 안내하고 4행에 같은 시각을 쓴다 (법률 L9-3, 시행령 62조의3). 다른 항목은 NULL.'
  ' 알림 종류는 2년 확인 안내 `MBR_AD_CONSENT_RECONFIRM`, 이용·제공 내역 통지 `MBR_PRIVACY_USAGE_NOTICE`(둘 다 2차)이고, 알림 결과 반영이 결과 확정 트랜잭션에서 도달 시각(도달 결과가 없으면 업체 접수 시각)을 쓴다 (C-265 A, C-266 A, 알림 NT-29 A·NT-30 A).'),
 ],
 idx=['함수 UK `UK_MBR_CONSENT_MEMBER_ID_CONSENT_ITEM_CD` (`CASE WHEN CURRENT_YN = \'Y\' THEN MEMBER_ID END`, `CASE WHEN CURRENT_YN = \'Y\' THEN CONSENT_ITEM_CD END`): 회원 × 항목마다 현재 행 최대 1개. 과거 행은 두 식이 모두 NULL이라 인덱스에 들어가지 않는다 (C-198 A)',
      'IX `IX_MBR_CONSENT_MEMBER_ID_CONSENT_ITEM_CD` (`MEMBER_ID`, `CONSENT_ITEM_CD`): FK 인덱스, 회원별 기록 조회, 회원 단위 DELETE (C-118 A)',
      '함수 IX `IX_MBR_CONSENT_CONSENT_ITEM_CD_AGREED_YN` (`CASE WHEN CURRENT_YN = \'Y\' THEN CONSENT_ITEM_CD END`, `CASE WHEN CURRENT_YN = \'Y\' THEN AGREED_YN END`): 광고 발송·통지 대상 추출. 현재 행만 담기므로 조회 SQL은 같은 식을 쓴다 (C-202 A)'],
 check=['`CK_MBR_CONSENT_AGREED_YN`: `TERMS_OF_SERVICE`, `PRIVACY_NOTICE` 행은 `AGREED_YN` = Y이고 `TERMS_VER` NOT NULL (C-117 A)',
        '`CK_MBR_CONSENT_TERMS_VER`: 개인정보 동의 7개와 임직원 재판매 제한(`MARKETING_PRIVACY_COLLECTION`, `BODY_INFORMATION`, `ADVERTISING_PLATFORM_SHARE`, `ANALYTICS_OVERSEAS_TRANSFER`, `REFUND_ACCOUNT_STORAGE`, `PURCHASE_PERSONALIZATION`, `PERSONALIZED_EXHIBITION`, `EMPLOYEE_RESALE_RESTRICTION`)는 `AGREED_YN` = Y이면 `TERMS_VER` NOT NULL. N이면 통과. 조건 컬럼(항목, 동의 여부)이 NOT NULL이라 NULL로 통과하지 않는다 (C-117 A, C-407 A)',
        '`CK_MBR_CONSENT_RESULT_LAST_NOTICE_SENT_AT`: 광고 수신 항목(`ADVERTISING_SMS`, `ADVERTISING_EMAIL`, `ADVERTISING_PUSH`, `NIGHT_ADVERTISING`)이 아니면 `RESULT_NOTICE_SENT_AT`은 NULL (법률 L9-2)',
        '`CK_MBR_CONSENT_LAST_NOTICE_SENT_AT`: `PRIVACY_USAGE_NOTICE`와 광고 수신 4개 항목(`ADVERTISING_SMS`, `ADVERTISING_EMAIL`, `ADVERTISING_PUSH`, `NIGHT_ADVERTISING`)이 아니거나 `CURRENT_YN` = N이면 `LAST_NOTICE_SENT_AT`은 NULL. 조건 컬럼이 NOT NULL이라 NULL로 통과하지 않는다 (C-201 A)'],
))

# ---------------------------------------------------------------- 13
T.append(dict(
 t='MBR_LEGAL_GUARDIAN_CONSENT', ko='미성년 회원 법정대리인 구매 동의', en='Legal Guardian Purchase Consent for Minor Member',
 desc='만 19세 미만 회원은 법정대리인 동의가 있어야 구매할 수 있다 (C-84). 회원 단위 포괄 동의를 1행으로 두고, 법정대리인이 월 구매 한도를 정할 수 있다 (C-86, C-95). 성년 도달·철회·탈퇴·재동의로 끝나면 종료 일시와 사유를 채운다 (C-88). 회원당 유효한 동의는 1개다. 주문 행이 근거 동의 ID를 참조한다 (C-90, 주문 도메인).',
 basis='13, 27-3, 컬럼 검토 C-84~C-90, C-92~C-96, 법률 L10, L12, 전자상거래법 13조 3항, 민법 5조·6조·146조', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='성년 도달·탈퇴 때 법정대리인 이름·요청 IP NULL, 보관 종료일(종료 후 5년과 성년 도달일 + 3년 중 늦은 날)이 지나면 나눠서 DELETE (C-89, C-93, C-96)', part='없음', keep='동의 종료(성년 도달·탈퇴) 후 5년과 성년 도달일 + 3년(민법 146조 취소권 행사 기간) 중 늦은 날까지. 이름·요청 IP는 종료 때 바로 NULL (C-89, C-93, C-96)', ldel=False, pii=True,
 cols=[
 ('LEGAL_GUARDIAN_CONSENT_ID','법정대리인 동의 고유 식별 번호','Legal Guardian Consent Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','동의 대상 미성년 회원 식별 번호','Minor Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('LEGAL_GUARDIAN_RELATION_CD','법정대리인 관계 코드','Legal Guardian Relation Code','VARCHAR(20)','N','','CK (값 목록)','부, 모, 후견인. 법정대리인이 직접 선택하고 실제 관계는 확인하지 않는다 (C-87).'),
 ('LEGAL_GUARDIAN_NM','법정대리인 실명','Legal Guardian Legal Name','VARCHAR(50)','Y','','','법정대리인 휴대폰 본인인증 결과의 실명. 평문 (C-72). 회원이 휴면이 되면 회원 이름과 함께 `SYS_PII_ARCHIVE`로 옮기고 NULL로 바꾸며, 휴면을 해제하면 되돌린다 (27-3, C-92). 휴면 중 성년이 되거나 직권·사망 탈퇴되면 옮겨 둔 이름도 지운다(본인 탈퇴는 휴면 해제 뒤 신청, C-143 A, C-149 A). 성년 도달·탈퇴 때 NULL (C-89).'),
 ('LEGAL_GUARDIAN_CI_HASH','법정대리인 본인인증 연계 정보 해시','Legal Guardian CI Hash','BINARY(32)','N','','','법정대리인 CI의 HMAC-SHA256. 회원 CI 해시와 같은 CI 전용 키를 쓰고 교체하지 않는다 (C-25). 동의한 사람이 같은 사람인지 대조하는 증빙이다. 본인인증 결과 만 19세 이상이어야 동의할 수 있다 (애플리케이션 검사). 회원 본인의 CI 해시와 같으면 거부한다 (애플리케이션 검사, C-94). 보관 기간은 테이블 보관 기준을 따른다 (C-89, C-96).'),
 ('MONTHLY_PURCHASE_LIMIT_AMT','법정대리인 지정 월 구매 한도 금액','Legal Guardian Monthly Purchase Limit Amount','DECIMAL(15,0)','Y','','CK','법정대리인이 동의할 때 정하는 달력 월 기준 구매 한도(원). NULL이면 한도 없음. 그 달 주문 결제 금액 합계(취소·반품 환불분 제외)가 한도를 넘는 주문은 막는다 (검사는 주문 도메인). 한도를 바꾸려면 법정대리인이 다시 동의하고 이전 동의는 새 동의로 대체(`REPLACED`)로 끝낸다 (C-95, 민법 6조).'),
 ('TERMS_VER','동의 당시 법정대리인 동의 안내문 버전','Legal Guardian Consent Notice Version at Consent','VARCHAR(20)','N','','','법정대리인이 동의한 화면 안내문(미성년자 취소권 안내 포함) 버전. 약관 버전 관리 방식(`MBR_CONSENT.TERMS_VER`)과 같다 (C-93). 법정 문서 `CLM_POLICY_DOCUMENT`의 `LEGAL_GUARDIAN_NOTICE` 버전을 값 참조하고 2차부터 매일 검증한다 (고객센터 CL-78 A, C-284 A).'),
 ('CONSENTED_AT','법정대리인 동의 일시','Legal Guardian Consented At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ('CONSENT_ENDED_AT','법정대리인 동의 종료 일시','Legal Guardian Consent Ended At',TS,'Y','','CK (테이블 수준)','NULL이면 유효한 동의. 성년 도달은 일 배치가 채운다.'),
 ('CONSENT_END_REASON_CD','법정대리인 동의 종료 사유 코드','Legal Guardian Consent End Reason Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','법정대리인 철회, 성년 도달, 회원 탈퇴, 새 동의로 대체. 철회하면 다음 주문부터 막는다.'),
 ('REQUEST_IP','법정대리인 동의 요청 IP 주소','Legal Guardian Consent Request IP Address','VARCHAR(45)','Y','','','증빙용. `MBR_CONSENT.REQUEST_IP`와 같은 구조다. 성년 도달·탈퇴 때 이름과 함께 NULL (C-93).'),
 ],
 idx=['함수 UK `UK_MBR_LEGAL_GUARDIAN_CONSENT_MEMBER_ID` (`CASE WHEN CONSENT_ENDED_AT IS NULL THEN MEMBER_ID END`): 회원당 유효한 동의 1개', 'IX `IX_MBR_LEGAL_GUARDIAN_CONSENT_MEMBER_ID` (FK 인덱스)'],
 check=['`CONSENT_ENDED_AT`과 `CONSENT_END_REASON_CD`는 함께 NULL이거나 함께 NOT NULL', '`MONTHLY_PURCHASE_LIMIT_AMT`는 NULL이거나 0보다 크다 (C-95)'],
))

T.append(dict(
 t='MBR_ADVERTISING_PLATFORM_SHARE_HIST', ko='외부 광고 플랫폼 회원 정보 제공 이력', en='Advertising Platform Member Information Share History',
 desc='맞춤형 광고를 위해 외부 광고 플랫폼에 회원을 보낸 이력 (38-10-1 C). 동의를 철회하면 이 테이블로 플랫폼을 찾아 삭제를 요청한다. 회원 × 플랫폼 × 세그먼트당 1행.',
 basis='38-10, 17-3', pk='대리 PK `AUTO_INCREMENT` + UK', cache='-', delete='삭제 완료 확인 일시 + 5년이 지나면 일 배치가 지운다. 탈퇴 확정은 동의 철회로 보고 같은 트랜잭션에서 모든 행을 삭제 요청 대상으로 표시한다(요청·확인 일시는 배치가 채움, C-244 A)', part='없음', keep='삭제 완료 확인 일시 + 5년 (동의 기록 탈퇴 후 5년 28-13과 맞춘 파기 증빙, 탈퇴하지 않은 회원의 동의 철회도 같음, C-244 A). 확인을 받지 못한 행은 운영자 처리 뒤 확인 일시를 채운다', ldel=False, pii=False,
 cols=[
 ('ADVERTISING_PLATFORM_SHARE_HIST_ID','광고 플랫폼 제공 이력 고유 식별 번호','Advertising Platform Share History Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','제공 대상 회원 식별 번호','Shared Member Identifier',ID,'N','','FK → `MBR_MEMBER`, UK1',''),
 ('EXTERNAL_VENDOR_ID','광고 플랫폼 업체 식별 번호','Advertising Platform Vendor Identifier',ID,'N','','FK → `SYS_EXTERNAL_VENDOR`, UK1','외부 업체 마스터는 시스템 정의서 (SY-20 A, C-256 A).'),
 ('SEGMENT_CD','제공한 마케팅 세그먼트 코드','Shared Marketing Segment Code','VARCHAR(50)','N','','UK1',''),
 ('FIRST_SHARED_AT','최초 제공 일시','First Shared At',TS,'N','','',''),
 ('LAST_SHARED_AT','최근 제공 일시','Last Shared At',TS,'N','','',''),
 ('DELETION_REQUESTED_AT','플랫폼 삭제 요청 일시','Platform Deletion Requested At',TS,'Y','','','동의 철회·개인화 거부·탈퇴 때. 탈퇴 확정은 동의 철회로 보고 모든 행을 요청 대상으로 둔다 (C-244 A).'),
 ('DELETION_CONFIRMED_AT','플랫폼 삭제 완료 확인 일시','Platform Deletion Confirmed At',TS,'Y','','','이 시각 + 5년이 지나면 행을 지운다(파기 증빙, C-244 A).'),
 ],
 idx=['UK `UK_MBR_ADVERTISING_PLATFORM_SHARE_HIST_MBR_ID_EXT_VND_ID_SEG_CD` (원래 이름 `UK_MBR_ADVERTISING_PLATFORM_SHARE_HIST_MEMBER_ID_EXTERNAL_VENDOR_ID_SEGMENT_CD`, MY-6 A)'], check=[],
))

# ---------------------------------------------------------------- 14 MBR_DELIVERY_ADDRESS
T.append(dict(
 t='MBR_DELIVERY_ADDRESS', ko='회원 배송지 주소록', en='Member Delivery Address Book',
 desc='회원이 등록한 배송지 (21-1 B). 기본 배송지는 회원 테이블의 `DEFAULT_DELIVERY_ADDRESS_ID`가 가리킨다 (21-2 변경, C-47). 회원당 최대 개수는 `SYS_CODE` 회원 정책 기준값 (C-64). 주문에는 스냅샷이 남는다.',
 basis='21, 22, 27-3, 28-4, 컬럼 검토 C-47, C-57~C-64', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='물리 삭제 (회원 소유 목록). 탈퇴 시 즉시. 휴면 전환 시 `SYS_PII_ARCHIVE`로 옮기고 운영 행은 지움, 해제 시 같은 ID로 되돌림 (C-62)', part='없음', keep='-', ldel=False, pii=False,
 cols=[
 ('DELIVERY_ADDRESS_ID','배송지 고유 식별 번호','Delivery Address Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','배송지 소유 회원 식별 번호','Owner Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('ADDRESS_ALIAS_NM','배송지 별칭','Delivery Address Alias Name','VARCHAR(20)','Y','','','예: 집, 회사.'),
 ('LAST_USED_AT','배송지 최근 사용 일시','Delivery Address Last Used At',TS,'Y','','','이 배송지로 주문할 때 갱신한다. 주문서 배송지 목록을 최근 사용 순으로 보여 주고, 기본 배송지를 지울 때 새 기본 배송지를 고르는 기준이다 (C-57 A, C-58 A). 쓴 적이 없으면 NULL.'),
 ('RECIPIENT_NM','수령인 이름','Recipient Name','VARCHAR(50)','N','','','평문 (회원 실명과 같은 기준, C-74). 수령인 휴대폰은 암호화를 유지한다.'),
 ('RECIPIENT_MOBILE_PHONE_NUMBER_ENC','수령인 휴대폰 번호 암호문','Recipient Mobile Phone Number Ciphertext','VARBINARY(49)','N','','',''),
 ('RECIPIENT_MOBILE_PHONE_NUMBER_HASH','수령인 휴대폰 번호 검색용 해시','Recipient Mobile Phone Number Search Hash','BINARY(32)','N','','IX','숫자만 남기는 정규화(회원 휴대폰 해시와 같은 규칙) 뒤 HMAC-SHA256. 회원이 아닌 수령인이 열람·정정·삭제·처리정지를 요청할 때(개인정보 보호법 35~37조) 그 사람이 들어 있는 배송지를 찾는 용도다. 업무 화면의 검색에는 쓰지 않는다 (C-63 A).'),
 ('HASH_KEY_VER','검색용 해시 계산 HMAC 키 버전','Search Hash HMAC Key Version','VARCHAR(10)','N',"'1'",'','수령인 휴대폰 해시를 계산한 HMAC 키 버전. 키 교체 방식은 회원 테이블과 같다 (C-25, C-63).'),
 ('POSTAL_CODE_VAL','우편번호 (5자리, 평문)','Postal Code (Five Digits, Plaintext)','VARCHAR(5)','N','','CK (숫자 5자리)','도서산간은 주문 때마다 이 값으로 판단 (22-4 B).'),
 ('ROAD_ADDR','도로명 주소','Road Name Address','VARCHAR(100)','N','','','평문 (C-72). 동·호수가 들어가는 상세 주소는 암호화한다. 분류어 `_ADDR` (C-76).'),
 ('LOT_NUMBER_ADDR','지번 주소','Lot Number Address','VARCHAR(100)','Y','','','평문 (C-72).'),
 ('DETAIL_ADDRESS_ENC','상세 주소 암호문','Detail Address Ciphertext','VARBINARY(229)','Y','','','평문 최대 200바이트.'),
 ('SIDO_CD','시도 코드 (생성 컬럼)','Province Code (Generated)','VARCHAR(2)','Y','','생성 컬럼 (VIRTUAL)','`GENERATED ALWAYS AS (SUBSTR(LEGAL_DONG_CD, 1, 2)) VIRTUAL`. 법정동 코드 앞 2자리라 따로 저장하지 않아 법정동 코드와 어긋날 수 없다. 법정동 코드가 NOT NULL이라 값은 항상 있다. 지역 분석용. 주문 배송지와 같은 방식이라 주문에 복사할 때 법정동 코드만 넘기면 된다 (22-3 A 변경, 주문 OC-102 A, C-115 A). 이름은 MySQL 용어로 바꿈 (C-240 A, 전에는 가상 컬럼).'),
 ('SIGUNGU_CD','시군구 코드 (생성 컬럼)','District Code (Generated)','VARCHAR(5)','Y','','생성 컬럼 (VIRTUAL)','`GENERATED ALWAYS AS (SUBSTR(LEGAL_DONG_CD, 1, 5)) VIRTUAL`. 시도 코드와 같은 방식 (22-3 A 변경, 주문 OC-102 A, C-115 A).'),
 ('LEGAL_DONG_CD','법정동 코드 (평문)','Legal Dong Code (Plaintext)','VARCHAR(10)','N','','CK (숫자 10자리)','주소 검색 API가 주소를 고를 때 함께 주는 법정동 코드. 여러 가구를 묶는 단위라 시도·시군구 코드(22-3)처럼 평문으로 두고 동 단위 지역 분석에 쓴다. 건물관리번호는 저장하지 않는다 (C-61 A). 값 목록은 행정표준코드 법정동 코드(외부 표준)이고 DB가 목록으로 검사하지 않아 공통코드에 두지 않는다 (C-228 B).'),
 ('DELIVERY_PLACE_CD','수령 장소 코드','Delivery Place Code','VARCHAR(20)','N','','CK (값 목록), CK (테이블 수준)','문 앞, 경비실, 택배함, 직접 수령, 기타. 값은 `SYS_CODE`(수령 장소 그룹). 택배사 연동과 배송 통계에 쓴다. 필수이고 기본값은 없다. 기타이면 배송 요청 사항이 필수이고, 다른 값이면 요청 사항은 선택이다 (C-60 A, 후속).'),
 ('DELIVERY_REQUEST_ENC','배송 요청 사항 암호문','Delivery Request Note Ciphertext','VARBINARY(329)','Y','','CK (테이블 수준)','평문 최대 300바이트. 수령 장소가 기타이면 필수, 다른 값이면 선택 (예: 문 앞 + 벨 누르지 마세요) (C-60). 고객이 비밀번호·연락처를 적을 수 있어 통째로 암호화한다 (C-59 C).'),
 ('ENTRANCE_ACCESS_METHOD_CD','공동현관 출입 방법 코드','Building Entrance Access Method Code','VARCHAR(20)','Y','','CK (값 목록), CK (테이블 수준)','공동현관 비밀번호 / 경비실 호출 / 자유 출입 / 기타. NULL이면 입력하지 않음(단독주택 등). 비밀이 아닌 출입 방법은 암호화하지 않는다. 주문 `ORD_ORDER`의 같은 이름 컬럼과 값이 같아 주문할 때 그대로 복사한다 (주문 OC-100 A, C-114 A).'),
 ('ENTRANCE_ACCESS_ENC','공동현관 출입 방법 암호문','Building Entrance Access Method Ciphertext','VARBINARY(129)','Y','','CK (테이블 수준)','공동현관 비밀번호나 기타 출입 방법. 출입 방법 코드가 비밀번호·기타이면 필수, 그 밖의 값이거나 코드가 NULL이면 NULL. 배송지는 행째 지우고 암호문만 따로 비우는 경우가 없어 주문(한 방향)과 달리 양방향으로 건다 (C-114 A). 평문 최대 100바이트. 출고할 때 택배사에만 넘긴다 (C-59 C).'),
 ],
 idx=['UK `UK_MBR_DELIVERY_ADDRESS_DELIVERY_ADDRESS_ID_MEMBER_ID` (`DELIVERY_ADDRESS_ID`, `MEMBER_ID`): 회원 테이블 기본 배송지 복합 FK의 참조 대상 (C-47). 기본 배송지 여부 컬럼과 함수 UK는 C-47로 삭제', 'IX `IX_MBR_DELIVERY_ADDRESS_MEMBER_ID`', 'IX `IX_MBR_DELIVERY_ADDRESS_RECIPIENT_MOBILE_PHONE_NUMBER_HASH` (수령인 권리 요청 대응, C-63)'],
 check=['`DELIVERY_PLACE_CD = OTHER`이면 `DELIVERY_REQUEST_ENC` NOT NULL (C-60). 다른 값이면 제약 없음', '`ENTRANCE_ACCESS_METHOD_CD` IN (`PASSWORD`, `OTHER`)이면 `ENTRANCE_ACCESS_ENC` NOT NULL. 코드가 NULL이거나 그 밖의 값이면 `ENTRANCE_ACCESS_ENC` NULL. 코드 NULL을 막으려고 일괄 NVL 없이 `ENTRANCE_ACCESS_METHOD_CD IS NULL OR ENTRANCE_ACCESS_METHOD_CD NOT IN (…)`으로 쓴다 (C-114 A)'],
))

# ---------------------------------------------------------------- 15
T.append(dict(
 t='MBR_WISHLIST_ITEM', ko='회원 위시리스트 상품 (스타일 × 컬러, 구매 예측 입력·결과 포함)', en='Member Wishlist Item (Style by Color, with Purchase Prediction Inputs and Result)',
 desc=('회원이 찜한 상품. 단위는 스타일 × 컬러 (23-2 B). 찜 1건마다 등록 경로·관심 사이즈·가격 관심·알림 반응과, 구매 예측 배치가 매일 쓰는 찜 이후 행동·관측 기준·예측 시점 가격·재고·30일 구매 확률을 함께 둔다 (C-210 A). '
       '찜 이후 행동 값은 외부 분석 도구가 분석용 식별자 × 스타일 컬러별로 돌려준 집계를 배치가 회원의 분석용 식별자로 찾아 채운다 (C-213 A, 선행 결정 12). 학습용 기준 시각별 입력·구매 결과는 DB에 남기지 않고 외부 분석 도구로 내보낸다 (C-211 B). '
       '개인화를 거부한 회원은 관측·예측 컬럼을 계산하지 않고 비우며 외부로도 보내지 않는다. 행동 분석 국외 이전에 동의하지 않은 회원은 외부 행동 값만 NULL이고 DB 원천 값과 예측은 계산한다 (C-217 A, 38-10-2). '
       '배치는 `FEATURE_WINDOW_END_AT`이 새 기준 시각보다 이른 행만 고치는 조건부 UPDATE로, 늦게 끝난 옛 배치가 새 값을 덮지 못하게 한다. 2026-12-02 C-212 A로 복합 PK를 대리 PK + UK로 바꿨다.'),
 basis='23, 18-2, 38-10, 선행 결정 1·12, 컬럼 검토 C-210~C-219', pk='대리 PK `AUTO_INCREMENT` + UK (C-212 A)', cache='-',
 delete='물리 삭제 (회원 소유 목록). 탈퇴 시 즉시. 다시 찜하면 새 행 번호 (C-212 A)', part='없음', keep='-', ldel=False, pii=False,
 cols=[
 ('WISHLIST_ITEM_ID','위시리스트 찜 건 고유 식별 번호','Wishlist Item Unique Identifier',ID,'N','','PK','찜 1건을 식별하는 대리 키. 지웠다가 다시 찜하면 새 번호라 옛 찜의 알림·예측·외부로 보낸 기록이 새 찜에 붙지 않는다 (C-212 A, 선행 결정 1).'),
 ('MEMBER_ID','위시리스트 소유 회원 식별 번호','Owner Member Identifier',ID,'N','','FK → `MBR_MEMBER`, UK',''),
 ('STYLE_COLOR_ID','찜한 스타일 컬러 식별 번호','Wishlisted Style Color Identifier',ID,'N','','FK → `PRD_STYLE_COLOR` (후보), UK, 복합 FK','(`MEMBER_ID`, `STYLE_COLOR_ID`)는 UK로 회원당 한 번만 찜한다 (C-212 A).'),
 ('WISHLISTED_AT','찜한 일시','Wishlisted At',TS,'N','CURRENT_TIMESTAMP(6)','','회원 찜은 접수 시각. 비회원 찜을 옮길 때는 클라이언트에 남은 찜 시각, 없으면 옮긴 시각 (C-214 A).'),
 ('WISHLIST_SOURCE_CD','찜 등록 화면 코드','Wishlist Source Screen Code','VARCHAR(30)','N','','CK (값 목록)','처음 찜한 화면. 같은 상품이라도 검색에서 직접 찾은 찜과 기획전·추천에서 담은 찜을 구분한다. 원래 화면을 모르는 이관 건은 `UNKNOWN` (C-214 A).'),
 ('WISHLIST_CHANNEL_CD','찜 등록 판매 채널 코드','Wishlist Sales Channel Code','VARCHAR(20)','Y','','CK (PC/MOBILE_WEB/APP)','처음 찜한 채널. 판매 채널 값 목록을 재사용하고, 값 목록 CK를 함께 고친다. 채널을 모르는 이관 건은 NULL (C-214 A).'),
 yn('GUEST_IMPORTED_YN','비회원 찜 이관 여부','Imported from Guest Wishlist Flag','N','로그인 때 클라이언트의 비회원 찜을 옮겨 만든 행은 Y (23-4). 옮기기 전의 행동은 관측하지 못했다는 표시 (C-214 A).'),
 ('SOURCE_EXHIBITION_ID','찜한 기획전 식별 번호','Source Exhibition Identifier',ID,'Y','','FK → `PRM_EXHIBITION`','기획전에서 찜했고 기획전 번호를 알면 채운다 (C-214 A). 기획전 삭제 트랜잭션(전시)이 먼저 그 기획전을 가리키는 위시리스트 칸을 NULL로 바꾼 뒤 지운다. `SET NULL`은 쓰지 않고 앱이 처리한다 (MY-9 A, 전시 PM-87 A, C-279 A).'),
 ('PREFERRED_SKU_ID','관심 사이즈 SKU 식별 번호','Preferred Size SKU Identifier',ID,'Y','','FK → `PRD_SKU` (복합 FK: SKU ID + 스타일 컬러 ID)','회원이 고른 사이즈. (`PREFERRED_SKU_ID`, `STYLE_COLOR_ID`)로 상품 SKU의 (SKU ID, 스타일 컬러 ID) UK를 참조해, 찜한 스타일·컬러가 아닌 SKU를 DB가 막는다 (C-215 A, 상품 넘김: `PRD_SKU`에 UK 추가). 고르지 않았으면 NULL.'),
 ('WISHLISTED_SALE_PRICE_AMT','찜할 당시 판매 가격 (원화)','Sale Price When Wishlisted (KRW)','DECIMAL(15,0)','Y','','CK (>= 0)','가격 인하 알림 판단 기준 (18-2 B, C-247 A로 둠).'),
 ('WISHLISTED_PRICE_HIST_ID','찜할 당시 적용 판매가 이력 식별 번호','Price History Applied When Wishlisted Identifier',ID,'Y','','FK → `PRD_PRICE_HIST`','찜할 때 그 컬러에 적용 중이던 가격 이력 행. 같은 가격이라도 어느 가격 변경 때 찜했는지 본다. 이관 건처럼 알 수 없으면 NULL (C-214 A).'),
 ('TARGET_PRICE_AMT','구매 희망 판매가 (원화)','Target Purchase Price (KRW)','DECIMAL(15,0)','Y','','CK (> 0)','회원이 정한 희망가. 정하지 않았으면 NULL (C-214 A).'),
 yn('PRICE_DROP_NOTIFICATION_YN','이 상품 가격 인하 알림 수신 여부','Price Drop Notification Flag for This Item','Y','상품별로 알림을 끌 수 있다. 회원 설정의 위시 가격 인하 알림(`MBR_MEMBER_SETTING.PRICE_DROP_NOTIFICATION_YN`, 18-2)과 광고 수신 동의가 모두 있어야 보낸다 (C-214 A).'),
 ('PRICE_DROP_NOTIFIED_AT','가격 인하 알림 최근 발송 일시','Price Drop Last Notified At',TS,'Y','','CK (테이블 수준)','알림 도메인이 발송 성공을 확인했을 때 채운다. 장바구니 가격 인하 알림(주문 OC-32 B)과 같은 방식 (C-214 A). 기준 시각은 알림 결과 반영의 도달 시각(도달 결과가 없으면 업체 접수 시각)이고 앱 푸시는 도달 결과가 없어 접수 시각이다 (C-265 A, 알림 NT-19 A).'),
 ('PRICE_DROP_NOTIFIED_PRICE_AMT','가격 인하 알림에 보여 준 판매가 (원화)','Sale Price Shown in Last Price Drop Notification (KRW)','DECIMAL(15,0)','Y','','CK (테이블 수준)','같은 가격은 다시 알리지 않고 더 내려가면 다시 판단한다. 발송 일시와 함께 NULL이거나 함께 NOT NULL (C-214 A).'),
 ('PRICE_DROP_NOTICE_CLICKED_AT','가격 인하 알림 클릭 일시','Price Drop Notification Clicked At',TS,'Y','','','알림을 눌러 상품을 연 마지막 시각. 알림 도메인이 클릭을 찜 건 번호로 넘겨 주면 채운다 (C-214 A, 알림 넘김).'),
 ('POST_WISHLIST_VIEW_30D_CNT','찜 이후 최근 30일 상품 조회 수','Product View Count in 30 Days After Wishlisting','INT','Y','','CK (>= 0), CK (테이블 수준)','기준 시각 전 30일(찜한 지 30일이 안 됐으면 찜한 뒤) 같은 스타일·컬러 조회 수. 외부 분석 도구 집계 (C-213 A). 관측했고 조회가 없으면 0, 관측하지 못하면 NULL.'),
 ('POST_WISHLIST_VIEW_DAY_30D_CNT','찜 이후 최근 30일 조회한 날짜 수','Days with Product Views in 30 Days After Wishlisting','INT','Y','','CK (테이블 수준)','하루에 5번 본 것과 3일에 걸쳐 5번 본 것을 가른다. 0~30, 조회 수 이하 (C-213 A).'),
 ('POST_WISHLIST_LAST_VIEWED_AT','찜 이후 마지막 상품 조회 일시','Last Product Viewed At After Wishlisting',TS,'Y','','','외부 분석 도구 집계 (C-213 A).'),
 ('POST_WISHLIST_CART_ADD_30D_CNT','찜 이후 최근 30일 장바구니 담기 횟수','Cart Add Count in 30 Days After Wishlisting','INT','Y','','CK (>= 0)','성공한 새 담기만 센다(수량 변경 제외, 지웠다 다시 담으면 2). 외부 분석 도구 집계 (C-213 A).'),
 ('POST_WISHLIST_LAST_CART_ADDED_AT','찜 이후 마지막 장바구니 담기 일시','Last Cart Added At After Wishlisting',TS,'Y','','','외부 분석 도구 집계 (C-213 A).'),
 ('POST_WISHLIST_LAST_ORDERED_AT','찜 이후 같은 상품 마지막 결제 일시','Last Paid At for This Item After Wishlisting',TS,'Y','','','찜한 뒤 같은 스타일·컬러를 결제한 마지막 시각. 주문 원천(결제 당시 옵션 기준)으로 배치가 채운다. 이미 산 찜을 가려낸다 (C-214 A).'),
 ('FEATURE_WINDOW_START_AT','행동 관측 시작 일시','Feature Observation Window Start At',TS,'Y','','CK (테이블 수준)','실제로 관측한 시작 시각. 찜한 지 2일이면 2일 전 (C-214 A).'),
 ('FEATURE_WINDOW_END_AT','예측 입력 기준 일시','Feature Reference At',TS,'Y','','CK (테이블 수준)','이 시각까지의 값만 쓴다. 조건부 UPDATE의 기준이라 늦게 끝난 옛 배치가 새 값을 덮지 못한다 (C-214 A).'),
 ('FEATURE_DEFINITION_VER','예측 입력 집계 규칙 버전','Feature Definition Version','VARCHAR(30)','Y','','CK (테이블 수준)','집계 규칙이 바뀐 앞뒤 값을 구분한다. 관측 시작·기준 일시와 함께 NULL이거나 함께 NOT NULL (C-214 A).'),
 ('FEATURE_SALE_PRICE_AMT','예측 기준 시점 판매가 (원화)','Sale Price at Feature Reference (KRW)','DECIMAL(15,0)','Y','','','기준 시각의 컬러 현재 판매가. 찜할 당시 판매가와 비교한다 (C-214 A).'),
 ('FEATURE_ORDERABLE_SKU_CNT','예측 기준 시점 주문 가능 사이즈 수','Orderable SKU Count at Feature Reference','INT','Y','','CK (>= 0)','일반 주문 가능 수량이 양수인 SKU 수. 수량은 모든 창고 현재고 행의 합계로 본다 (C-216 닫음, IC-355 B).'),
 ('FEATURE_PREFERRED_SKU_ORDERABLE_QTY','예측 기준 시점 관심 사이즈 주문 가능 수량','Preferred SKU Orderable Quantity at Feature Reference','INT','Y','','CK (>= 0)','관심 사이즈의 모든 창고 일반 주문 가능 수량 합계 (IC-355 B, 창고별 수량의 합). 관심 사이즈를 고르지 않았으면 NULL (C-214 A).'),
 ('PURCHASE_PROBABILITY_30D_RT','향후 30일 구매 확률 (퍼센트)','Purchase Probability in 30 Days (Percent)','DECIMAL(5,2)','Y','','CK (0~100), CK (테이블 수준)','기준 시각 뒤 30일 안에 이 스타일·컬러를 결제할 확률. 다른 `_RT`처럼 퍼센트 (C-218 B). 계산하지 않았으면 NULL이라 0%와 구분한다.'),
 ('PREDICTION_MODEL_VER','구매 예측 모델 버전','Purchase Prediction Model Version','VARCHAR(50)','Y','','CK (테이블 수준)','점수가 바뀐 이유가 행동인지 모델 교체인지 가른다 (C-214 A).'),
 ('PREDICTION_CALCULATED_AT','구매 예측 계산 일시','Purchase Prediction Calculated At',TS,'Y','','CK (테이블 수준)','실제 계산이 끝난 시각. 입력 기준 일시와 따로다 (C-214 A).'),
 ('PREDICTION_BATCH_RUN_ID','구매 예측 배치 실행 식별 번호','Purchase Prediction Batch Run Identifier',ID,'Y','','','잘못 계산된 실행의 점수만 찾아 다시 계산한다. 배치 실행 이력 `SYS_BATCH_RUN.BATCH_RUN_ID` 값 참조이고 FK는 걸지 않는다 (C-214 A, 배치 BT-21 A, C-256 A).'),
 ],
 idx=['UK `UK_MBR_WISHLIST_ITEM_MEMBER_ID_STYLE_COLOR_ID` (`MEMBER_ID`, `STYLE_COLOR_ID`): 회원당 한 번만 찜 (C-212 A)',
      'IX `IX_MBR_WISHLIST_ITEM_STYLE_COLOR_ID` (가격 인하·재입고 대상 추출)',
      'FK `FK_MBR_WISHLIST_ITEM_PREFERRED_SKU_ID` (`PREFERRED_SKU_ID`, `STYLE_COLOR_ID`) → `PRD_SKU` (`SKU_ID`, `STYLE_COLOR_ID`) UK (상품 넘김). IX `IX_MBR_WISHLIST_ITEM_PREFERRED_SKU_ID`: 복합 FK 컬럼 전체 (C-215 A)',
      'IX `IX_MBR_WISHLIST_ITEM_WISHLISTED_PRICE_HIST_ID` (FK 인덱스)',
      'IX `IX_MBR_WISHLIST_ITEM_SOURCE_EXHIBITION_ID` (FK 인덱스, 기획전 삭제 때 칸 비움, C-279 A)',
      'IX `IX_MBR_WISHLIST_ITEM_FEATURE_WINDOW_END_AT` (예측 배치 진행 확인)'],
 check=['`PRICE_DROP_NOTIFIED_AT`과 `PRICE_DROP_NOTIFIED_PRICE_AMT`는 함께 NULL이거나 함께 NOT NULL (C-214 A)',
        '`FEATURE_WINDOW_START_AT`, `FEATURE_WINDOW_END_AT`, `FEATURE_DEFINITION_VER`는 함께 NULL이거나 함께 NOT NULL. 셋 다 있으면 `FEATURE_WINDOW_START_AT <= FEATURE_WINDOW_END_AT` (C-214 A)',
        '`POST_WISHLIST_VIEW_DAY_30D_CNT`는 NULL이거나 0~30이고, 조회 수와 함께 있으면 `POST_WISHLIST_VIEW_DAY_30D_CNT <= POST_WISHLIST_VIEW_30D_CNT`. 한쪽이 NULL이면 비교는 통과 (규칙 4)',
        '`PURCHASE_PROBABILITY_30D_RT`, `PREDICTION_MODEL_VER`, `PREDICTION_CALCULATED_AT`은 함께 NULL이거나 함께 NOT NULL. 확률은 0~100 (C-218 B)',
        '`TARGET_PRICE_AMT`는 NULL이거나 0보다 큼, `WISHLISTED_SALE_PRICE_AMT`는 NULL이거나 0 이상'],
))

# ---------------------------------------------------------------- 15-2 (2026-11-24 상품 도메인에서 추가)
T.append(dict(
 t='MBR_RESTOCK_NOTIFICATION_REQUEST', ko='회원 재입고 알림 신청 (SKU 단위)', en='Member Restock Notification Request (SKU Level)',
 desc='품절된 SKU의 재입고 알림 신청 (상품 결정 36 B, 테이블은 회원 도메인 36-1). 단순 연결이라 복합 PK. 회원 소유 목록이라 물리 삭제한다: 회원 취소, 단종(상품 결정 42 세부 B), 휴면 전환(R-6 A), 탈퇴 확정 때 즉시, 발송한 행은 발송 30일 뒤(R-1 B), 발송하지 않은 행은 신청 90일 뒤(R-3 B) 매일 배치. 발송은 재입고 알림 수신 여부가 Y인 회원에게만 하고, 수신이 꺼져 있어도 신청은 남긴다 (R-2 B). 입고 수량 × 5배까지 신청 순서대로 보내고 나머지는 다음 입고 때 이어서 보낸다 (R-5 B). 회원당 50개까지 (애플리케이션 검사, R-4 B). 일수·상한·배수는 `MEMBER_POLICY` 정책값 (R-9 B). '
      '신청 행을 지우는 모든 처리(회원 취소, 단종, 휴면 전환, 탈퇴 확정, 발송 30일 뒤, 신청 90일 뒤)는 같은 처리에서 그 회원·SKU의 장바구니 `ORD_CART.RESTOCK_REQUESTED_YN`을 N으로 돌린다 (주문 OC-49 B). R 번호는 상품 컬럼 검토 결정 (`상품_컬럼검토_결정.pdf`).',
 basis='상품 결정 36 B, 36-1, 42 세부 B, 상품 컬럼 검토 R-1~R-9, 18-2, 주문 OC-49 B, OC-51 B, OC-53 A', pk='복합 PK (MEMBER_ID, SKU_ID)', cache='-', delete='물리 삭제 (회원 소유 목록). 탈퇴 확정·휴면 전환 때 즉시, 발송 30일 뒤·신청 90일 뒤 배치', part='없음', keep='발송 뒤 30일, 미발송 신청은 신청 뒤 90일', ldel=False, pii=False,
 cols=[
 ('MEMBER_ID','신청 회원 식별 번호','Requesting Member Identifier',ID,'N','','PK, FK → `MBR_MEMBER`',''),
 ('SKU_ID','신청 SKU 식별 번호','Requested SKU Identifier',ID,'N','','PK, FK → `PRD_SKU` (후보)','사이즈까지 정한 단위로 신청한다 (상품 결정 36 B).'),
 ('REQUESTED_AT','신청 일시','Requested At',TS,'N','CURRENT_TIMESTAMP(6)','','발송 순서(R-5 B)와 유효 기간(R-3 B)의 기준. 발송 뒤 같은 SKU를 다시 신청하면 지금 시각으로 갱신한다 (R-8 A).'),
 ('REQUEST_SOURCE_CD','신청 경로 코드','Request Source Code','VARCHAR(30)','N','','CK (값 목록)','마지막으로 신청한 화면. 다른 화면에서 같은 SKU를 다시 신청하면 그 경로로 바꾼다 (주문 OC-51 B, OC-53 A). 예: 상품 상세에서 신청한 니트 M을 장바구니에서 다시 신청하면 `CART`.'),
 ('NOTIFICATION_SENT_AT','알림 발송 일시','Notification Sent At',TS,'Y','','','NULL = 발송 대기. 발송 배치가 기록하고 30일 뒤 행을 지운다 (R-1 B). 다시 신청하면 NULL로 되돌린다 (R-8 A). 발송 기록 원본은 알림 도메인 통합 발송 이력.'),
 ],
 idx=['IX `IX_MBR_RESTOCK_NOTIFICATION_REQUEST_SKU_ID_REQUESTED_AT` (입고 때 신청 순서대로 대상 추출, R-5 B)'], check=[],
))
# ---------- 15-3 (2026-12-05 상품 PC-43 A의 넘김, C-249 A)
T.append(dict(
 t='MBR_LAUNCH_NOTIFICATION_REQUEST', ko='회원 발매 알림 신청 (스타일 컬러 단위)', en='Member Launch Notification Request (Style Color Level)',
 desc=('발매 전 "Coming Soon"으로 공개된 컬러의 판매 시작 알림 신청 (상품 PC-43 A, C-249 A). 재입고 알림 신청과 같은 모양으로 따로 둔다. 발매는 컬러 단위 일정이라(상품 PC-126 A, PC-127 A) 사이즈를 고르지 않는다. '
       '판매 시작 전 공개된 컬러에만 신청할 수 있다(애플리케이션 검사). 단순 연결이라 복합 PK. 회원 소유 목록이라 물리 삭제한다: 회원 취소, 컬러 단종, 휴면 전환, 탈퇴 확정 때 즉시(재입고와 같음), '
       '발송한 행은 발송 30일 뒤, 판매가 시작됐는데 발송하지 않은 행은 판매 시작 + 30일 뒤 매일 배치. 발송은 발매 알림 수신 여부가 Y인 회원에게만 하고, 수신이 꺼져 있어도 신청은 남긴다 (C-250 A)'),
 basis='상품 PC-43 A, PC-126 A, PC-127 A, C-249 A, C-250 A, 18-2', pk='복합 PK (MEMBER_ID, STYLE_COLOR_ID)', cache='-',
 delete='물리 삭제 (회원 소유 목록). 회원 취소·컬러 단종·휴면 전환·탈퇴 확정 때 즉시, 발송 30일 뒤·판매 시작 30일 뒤 배치', part='없음',
 keep='발송 뒤 30일, 미발송 신청은 판매 시작 뒤 30일', ldel=False, pii=False,
 cols=[
 ('MEMBER_ID','신청 회원 식별 번호','Requesting Member Identifier',ID,'N','','PK, FK → `MBR_MEMBER`',''),
 ('STYLE_COLOR_ID','신청 스타일 컬러 식별 번호','Requested Style Color Identifier',ID,'N','','PK, FK → `PRD_STYLE_COLOR` (후보)',
  '컬러 단위로 신청한다. 알림 시각은 그 컬러의 판매 시작 일시(NULL이면 스타일 판매 시작 일시, 상품 PC-126 A)이고, 블랙만 먼저 열려도 카멜 신청자에게는 보내지 않는다 (C-249 A).'),
 ('REQUESTED_AT','신청 일시','Requested At',TS,'N','CURRENT_TIMESTAMP(6)','','발송 순서의 기준.'),
 ('NOTIFICATION_SENT_AT','알림 발송 일시','Notification Sent At',TS,'Y','','','NULL = 발송 대기. 발송 배치가 기록하고 30일 뒤 행을 지운다(재입고 R-1 B와 같음). 발송 기록 원본은 알림 도메인 통합 발송 이력.'),
 ],
 idx=['IX `IX_MBR_LAUNCH_NOTIFICATION_REQUEST_STYLE_COLOR_ID_REQUESTED_AT` (판매 시작 때 신청 순서대로 대상 추출, FK 인덱스 겸함)'], check=[],
))

# ---------------------------------------------------------------- 16
T.append(dict(
 t='MBR_RECENTLY_VIEWED_ITEM', ko='회원 최근 본 상품 (스타일 × 컬러)', en='Member Recently Viewed Item (Style by Color)',
 desc='회원이 최근 본 상품 (선행 결정 9, 23-3 C). 같은 상품을 다시 보면 시각을 갱신한다. 화면에는 최근 50개, 30일 지난 행은 배치가 나눠서 삭제.',
 basis='23, 38-8', pk='복합 PK (MEMBER_ID, STYLE_COLOR_ID)', cache='-', delete='물리 삭제: 30일 경과 행 배치, 탈퇴 시 즉시', part='없음', keep='30일', ldel=False, pii=False,
 cols=[
 ('MEMBER_ID','상품을 본 회원 식별 번호','Viewer Member Identifier',ID,'N','','PK, FK → `MBR_MEMBER`',''),
 ('STYLE_COLOR_ID','본 스타일 컬러 식별 번호','Viewed Style Color Identifier',ID,'N','','PK, FK → `PRD_STYLE_COLOR` (후보)',''),
 ('LAST_VIEWED_AT','최근 조회 일시','Last Viewed At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ('VIEW_CNT','30일 안 조회 횟수','View Count Within Retention Period','INT','N','1','CK (>= 1)','선호 추론 가중치에 쓴다 (38-3, C-247 A로 둠).'),
 ],
 idx=['IX `IX_MBR_RECENTLY_VIEWED_ITEM_MEMBER_ID_LAST_VIEWED_AT`', 'IX `IX_MBR_RECENTLY_VIEWED_ITEM_LAST_VIEWED_AT` (정리 배치)'], check=[],
))

# ---------------------------------------------------------------- 17
T.append(dict(
 t='MBR_PREFERENCE', ko='회원 취향 선호 점수 (차원 × 대상 × 출처)', en='Member Preference Score (Dimension by Target by Source)',
 desc='회원 취향을 차원·대상·출처별 점수(0~100)로 저장 (38-4 B, 38-5 C). 행동이 있을 때마다 즉시 갱신하고 시간 감쇠를 적용 (38-8).',
 basis='38', pk='대리 PK `AUTO_INCREMENT` + UK', cache='-', delete='물리 삭제. 탈퇴 확정 즉시 그 회원의 행을 모두 지운다(28-4 목록에 더함, 유예 중에는 갱신만 멈춤, C-242 A)', part='없음', keep='-', ldel=False, pii=False,
 cols=[
 ('PREFERENCE_ID','회원 선호 고유 식별 번호','Member Preference Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','선호 보유 회원 식별 번호','Member Identifier',ID,'N','','FK → `MBR_MEMBER`, UK1',''),
 ('PREFERENCE_DIMENSION_CD','취향 차원 코드','Preference Dimension Code','VARCHAR(30)','N','','CK (값 목록), UK1','카테고리, 스타일 무드, 핏, 가격대 (38-1).'),
 ('TARGET_CD','코드형 선호 대상 값','Code-Type Preference Target','VARCHAR(50)','Y','','UK1','무드·핏·가격대의 `SYS_CODE` 값.'),
 ('CATEGORY_ID','카테고리형 선호 대상 식별 번호','Category-Type Preference Target Identifier',ID,'Y','','FK → `PRD_CATEGORY` (후보), UK1','결정 때 이름은 `TARGET_ID`. FK는 참조 PK와 같은 이름을 쓰는 규칙에 따라 바꿨다 (C-248 A). '
  '사용 중지된 분류(`USE_YN` = N)는 새로 고를 수 없고, 이미 고른 선호 행은 그대로 두어 "판매 종료 분류"로 표시한다. 후속 분류가 있으면 안내만 하고 자동으로 옮기거나 지우지 않는다 (상품 PC-212 C, PC-214 A, C-251 A).'),
 ('PREFERENCE_SCORE_VAL','선호 점수 (0~100)','Preference Score','DECIMAL(5,2)','N','0','CK (0~100)','반품 음수 가중치는 0에서 멈춤.'),
 ('PREFERENCE_SOURCE_CD','선호 출처 코드','Preference Source Code','VARCHAR(20)','N','','CK (값 목록), UK1','고객 선택과 행동 추론을 따로 저장 (38-7 B).'),
 ('LAST_CALCULATED_AT','선호 점수 최종 계산 일시','Preference Score Last Calculated At',TS,'N','CURRENT_TIMESTAMP(6)','','다음 갱신 때 경과 시간만큼 감쇠 (38-8-2 B).'),
 ],
 idx=[('함수 UK `UK_MBR_PREFERENCE_MBR_ID_PREF_DIM_CD_TGT_CD_CAT_ID_PREF_SRC_CD` (원래 이름 `UK_MBR_PREFERENCE_MEMBER_ID_PREFERENCE_DIMENSION_CD_TARGET_CD_CATEGORY_ID_PREFERENCE_SOURCE_CD`, MY-6 A) '
       '(`MEMBER_ID`, `PREFERENCE_DIMENSION_CD`, `(COALESCE(TARGET_CD, \'\'))`, `(COALESCE(CATEGORY_ID, 0))`, `PREFERENCE_SOURCE_CD`): 대상 코드와 카테고리 ID 중 하나는 늘 NULL이라(38-6 B) '
       '일반 복합 UK는 MySQL에서 어떤 중복도 막지 못한다. 빈 문자열과 0은 실제 코드 값·ID로 쓰지 않는다 (C-233 A)'), 'IX `IX_MBR_PREFERENCE_PREFERENCE_DIMENSION_CD_TARGET_CD` (세그먼트 추출)'],
 check=['`TARGET_CD`와 `CATEGORY_ID` 중 정확히 하나만 값 (38-6 B)', '차원이 `CATEGORY`면 `CATEGORY_ID`, 아니면 `TARGET_CD`'],
))

# ---------------------------------------------------------------- 18
T.append(dict(
 t='MBR_PROFILE_IMAGE', ko='회원 프로필 이미지 (검수 포함)', en='Member Profile Image with Inspection',
 desc='회원 프로필 이미지와 검수 상태 (37-3 C). 교체하면 새 행을 만들고 이전 행의 현재 사용 여부를 N으로 바꾼다.',
 basis='37-3', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='탈퇴 확정 즉시 모든 행과 저장소 파일을 물리 삭제한다(28-4 목록에 더함). 탈퇴 전에도 교체로 `CURRENT_YN` = N이 된 이전 행은 교체 뒤 일 배치가 파일과 함께 지운다 (C-241 A)', part='없음', keep='현재 사용 중인 행만 (C-241 A)', ldel=False, pii=False,
 cols=[
 ('PROFILE_IMAGE_ID','프로필 이미지 고유 식별 번호','Profile Image Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','이미지 소유 회원 식별 번호','Owner Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('IMAGE_URL','이미지 저장소 경로','Image Storage URL','VARCHAR(1000)','N','','',''),
 ('IMAGE_FILE_SIZE_VAL','이미지 파일 크기 (바이트)','Image File Size in Bytes','BIGINT','N','','CK (> 0)',''),
 ('IMAGE_WIDTH_VAL','이미지 가로 픽셀','Image Width in Pixels','INT','Y','','',''),
 ('IMAGE_HEIGHT_VAL','이미지 세로 픽셀','Image Height in Pixels','INT','Y','','',''),
 ('INSPECTION_STATUS_CD','이미지 검수 상태 코드','Image Inspection Status Code','VARCHAR(20)','N',"'PENDING'",'CK (값 목록)',''),
 ('INSPECTOR_ADMIN_USER_ID','이미지 검수 관리자 식별 번호','Inspector Administrator Identifier',ID,'Y','','FK → `SYS_ADMIN_USER`','관리자 `SYS_ADMIN_USER.ADMIN_USER_ID` FK (관리자 AD-1 A, C-273 A).'),
 ('INSPECTED_AT','이미지 검수 일시','Image Inspected At',TS,'Y','','',''),
 ('INSPECTION_REJECTION_REASON_DESC','이미지 검수 반려 사유','Image Inspection Rejection Reason','VARCHAR(167)','Y','','',''),
 yn('CURRENT_YN','현재 사용 중인 프로필 이미지 여부','Current Profile Image Flag','N','회원당 Y는 1개 (함수 UK).'),
 ],
 idx=['함수 UK (CASE WHEN CURRENT_YN = \'Y\' THEN MEMBER_ID END)', 'IX `IX_MBR_PROFILE_IMAGE_INSPECTION_STATUS_CD` (검수 대기 목록)', 'IX `IX_MBR_PROFILE_IMAGE_INSPECTOR_ADMIN_USER_ID` (FK, MySQL이 FK에 요구하는 인덱스, C-273 A)'], check=[],
))

# ---------------------------------------------------------------- 19
T.append(dict(
 t='MBR_SAVED_PAYMENT_METHOD', ko='회원 저장 결제수단 (PG 빌링키)', en='Member Saved Payment Method (PG Billing Key)',
 desc='자사 원클릭 결제용 카드 등록 정보 (40-1 D, 40-2 B). 카드번호는 PG가 보관하고 빌링키만 암호화해 저장한다. 삭제는 PG 빌링키 삭제 API 성공 후 물리 삭제, 실패하면 삭제 대기 상태로 두고 앱 배치가 재시도 (47-1 A).',
 basis='40, 42, 47', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='물리 삭제 (PG API 성공 후)', part='없음', keep='-', ldel=False, pii=False,
 cols=[
 ('SAVED_PAYMENT_METHOD_ID','저장 결제수단 ID','Saved Payment Method Unique Identifier',ID,'N','','PK',''),
 ('MEMBER_ID','회원 ID','Owner Member Identifier',ID,'N','','FK → `MBR_MEMBER`',''),
 ('PG_CD','빌링키 발급 PG 코드','Billing Key Issuing Payment Agency Code','VARCHAR(30)','N','','','복수 PG (선행 결정 13-1). 값 목록은 결제 도메인.'),
 ('PAYMENT_METHOD_CD','저장 결제 수단 코드','Saved Payment Method Type Code','VARCHAR(30)','N','','CK (값 목록)','저장한 결제수단의 결제 수단. 값 목록은 결제 `PAY_PAYMENT.PAYMENT_METHOD_CD`(결제결정 1-4 A)를 재사용하고, 값 목록 CK를 함께 고친다. 공통코드는 `PAYMENT_METHOD` 그룹(결제가 재사용, C-225 B). 저장할 수 없는 값(가상계좌, 계좌이체 등)은 애플리케이션이 막는다 (C-220 A). 신용·체크 구분은 이 컬럼이 아니다.'),
 ('BILLING_KEY_ENC','PG 빌링키 암호문','PG Billing Key Ciphertext','VARBINARY(229)','N','','','평문 최대 200바이트 (25-1 A).'),
 ('CARD_COMPANY_CD','카드사 코드','Card Company Code','VARCHAR(20)','Y','','','`SYS_CODE`(카드사 그룹).'),
 ('MASKED_CARD_NO','마스킹 카드 번호','PG-Provided Masked Card Number','VARCHAR(30)','Y','','','외부에서 받은 마스킹 값을 그대로 저장 (선행 결정 5).'),
 ('PAYMENT_METHOD_ALIAS_NM','결제수단 별칭','Payment Method Alias Name','VARCHAR(20)','Y','','',''),
 yn('DEFAULT_YN','기본 결제수단 여부','Default Payment Method Flag','N','회원당 Y는 1개 (40-3 B).'),
 ('SAVED_PAYMENT_METHOD_STATUS_CD','저장 결제수단 상태 코드','Saved Payment Method Status Code','VARCHAR(30)','N',"'ACTIVE'",'CK (값 목록)','사용 중, 삭제 대기 (47-1 A).'),
 ('BILLING_KEY_DELETION_RETRY_CNT','빌링키 삭제 재시도 횟수','Billing Key Deletion Retry Count','INT','N','0','CK (>= 0)',''),
 ('LAST_BILLING_KEY_DELETION_ATTEMPTED_AT','빌링키 삭제 마지막 시도 일시','Billing Key Deletion Last Attempted At',TS,'Y','','',''),
 ],
 idx=['함수 UK (CASE WHEN DEFAULT_YN = \'Y\' AND SAVED_PAYMENT_METHOD_STATUS_CD = \'ACTIVE\' THEN MEMBER_ID END)', 'IX `IX_MBR_SAVED_PAYMENT_METHOD_MEMBER_ID`', 'IX `IX_MBR_SAVED_PAYMENT_METHOD_SAVED_PAYMENT_METHOD_STATUS_CD` (재시도 배치)'], check=[],
))

# ---------------------------------------------------------------- 20
T.append(dict(
 t='MBR_ACCOUNT_MERGE_HIST', ko='회원 계정 병합 이력', en='Member Account Merge History',
 desc='중복 계정을 병합할 때마다 1행 (29-4 B). 흡수된 계정과 남는 계정, 옮긴 금액·건수를 남긴다. 처리자는 생성자 컬럼: 회원이 신청하면 `MEMBER`, 관리자가 처리하면 `ADMIN` (C-175 C). '
  '병합 규칙 (C-174~C-180): 남는 계정은 본인인증 뒤 회원이 고르고 CI는 같은 트랜잭션에서 남는 계정으로 옮긴다. 정지·탈퇴 유예·탈퇴·병합됨 계정은 병합할 수 없고 휴면은 해제 뒤 병합한다. '
  '이름·생년월일·휴대폰은 병합 때 받은 본인인증 결과(관리자 처리는 CI 있는 계정 값), 이메일은 두 계정 중 인증된 주소를 회원이 고르고, 흡수된 계정의 개인정보는 병합 때 NULL. '
  '실적 캐시는 합치고 등급은 두 계정 중 높은 쪽(수동 등급이면 수동 여부·사유·만료일도), 등급 변경 이력에 사유 `MERGE` 행. 선택 동의는 회원 신청이면 병합 화면에서 다시 받고 관리자 처리면 하나라도 철회했으면 철회, 동의 이력 경로 `MERGE`. '
  '로그인 수단·배송지·위시리스트·재입고 알림은 옮기고(겹치는 행은 하나, 기본값은 남는 계정 것), 기기·리프레시 토큰·저장 결제수단(PG 해지 뒤)·최근 본 상품·취향 점수·프로필 이미지·태그는 지우며, 임직원 할인 한도는 같은 연도 사용액을 합친다.',
 basis='29, C-174~C-181', pk='대리 PK `AUTO_INCREMENT`', cache='-', delete='이력: 병합 뒤 10년이 지나면 물리 삭제 (C-181 B)', part='없음', keep='병합 뒤 10년 (C-181 B, 주문 10년 경과 삭제 28-9와 맞춤)', ldel=False, pii=False,
 cols=[
 ('ACCOUNT_MERGE_HIST_ID','계정 병합 이력 고유 식별 번호','Account Merge History Unique Identifier',ID,'N','','PK',''),
 ('SOURCE_MEMBER_ID','흡수되는 회원 식별 번호','Source (Absorbed) Member Identifier',ID,'N','','FK → `MBR_MEMBER`','병합 후 상태 `MERGED`. 이메일·휴대폰·이름·생년월일·CI 등 개인정보는 병합 때 NULL (C-100 C, C-176 B).'),
 ('TARGET_MEMBER_ID','남는 회원 식별 번호','Target (Surviving) Member Identifier',ID,'N','','FK → `MBR_MEMBER`','본인인증 뒤 회원이 고른 계정 (C-174 C). 관리자 처리는 고객이 고른 계정.'),
 ('MERGED_AT','계정 병합 일시','Account Merged At',TS,'N','CURRENT_TIMESTAMP(6)','',''),
 ('MOVED_POINT_AMT','이전한 적립금 (원화)','Moved Point Amount (KRW)','DECIMAL(15,0)','N','0','CK (>= 0)','원장 이동 거래 합계 (29-2 A).'),
 ('MOVED_DEPOSIT_AMT','이전한 예치금 (원화)','Moved Deposit Amount (KRW)','DECIMAL(15,0)','N','0','CK (>= 0)',''),
 ('MOVED_COUPON_CNT','이전한 쿠폰 수','Moved Coupon Count','INT','N','0','CK (>= 0)',''),
 ('MOVED_ORDER_CNT','회원 ID를 바꾼 주문 수','Reassigned Order Count','INT','N','0','CK (>= 0)','29-3 B.'),
 ('MOVED_REVIEW_CNT','회원 ID를 바꾼 리뷰 수','Reassigned Review Count','INT','N','0','CK (>= 0)',''),
 ('MERGE_REASON_DESC','계정 병합 사유','Account Merge Reason','VARCHAR(167)','Y','','',''),
 ],
 idx=['IX `IX_MBR_ACCOUNT_MERGE_HIST_SOURCE_MEMBER_ID`, `IX_MBR_ACCOUNT_MERGE_HIST_TARGET_MEMBER_ID`'], check=['`SOURCE_MEMBER_ID <> TARGET_MEMBER_ID`'],
))

# ---------------------------------------------------------------- C-168 C (2026-11-30): 회원 테이블을 3개로 나눔
# 옮긴 컬럼의 정의는 위 MBR_MEMBER 자리에 그대로 두고 여기서 새 테이블로 옮긴다. 확정 표시는 비운다 (C-173 B).
import re as _re
_ELIG = ['EMPLOYEE_YN', 'EMPLOYEE_VERIFIED_AT', 'EMPLOYEE_COMPANY_EMAIL_HASH', 'EMPLOYEE_REVERIFICATION_DUE_DT', 'QUALIFICATION_APPLICATION_TYPE_CD', 'QUALIFICATION_APPROVAL_STATUS_CD', 'QUALIFICATION_APPLIED_AT', 'INFLUENCER_SNS_CHANNEL_CD', 'INFLUENCER_SNS_ACCOUNT_URL', 'INFLUENCER_FOLLOWER_CNT', 'QUALIFICATION_APPROVER_ADMIN_USER_ID', 'QUALIFICATION_APPROVED_AT', 'QUALIFICATION_END_DT', 'QUALIFICATION_REJECTION_REASON_DESC', 'QUALIFICATION_REVOCATION_REASON_DESC', 'ORDER_RESTRICTED_YN', 'PAYMENT_RESTRICTED_YN', 'COUPON_POINT_RESTRICTED_YN', 'REVIEW_RESTRICTED_YN', 'INQUIRY_RESTRICTED_YN', 'SANCTION_REVIEW_TARGET_YN', 'RECENT_TWELVE_MONTH_PURCHASE_CONFIRMED_AMT', 'TOTAL_PURCHASE_CONFIRMED_AMT', 'LAST_PURCHASE_DT', 'FIRST_PURCHASE_DT', 'RETURN_RT', 'PURCHASE_STATISTICS_CALCULATED_AT']
_SETG = ['PAYMENT_PIN_HASH', 'PAYMENT_PIN_FAIL_CNT', 'PAYMENT_PIN_LOCKED_AT', 'LAST_SAVED_PAYMENT_METHOD_ID', 'CONSECUTIVE_PAYMENT_FAIL_CNT', 'LAST_PAYMENT_FAILED_AT', 'CASH_RECEIPT_PURPOSE_CD', 'CASH_RECEIPT_IDENTIFIER_TYPE_CD', 'CASH_RECEIPT_IDENTIFIER_NUMBER_ENC', 'REFUND_BANK_CD', 'REFUND_ACCOUNT_NUMBER_ENC', 'REFUND_ACCOUNT_HOLDER_NM', 'REFUND_ACCOUNT_VERIFIED_AT', 'REFUND_ACCOUNT_VERIFICATION_RESULT_CD', 'RESTOCK_NOTIFICATION_YN', 'LAUNCH_NOTIFICATION_YN', 'PRICE_DROP_NOTIFICATION_YN', 'POINT_EXPIRATION_NOTIFICATION_YN', 'GRADE_CHANGE_NOTIFICATION_YN', 'REVIEW_REQUEST_NOTIFICATION_YN', 'PERSONALIZATION_REJECTED_YN', 'HEIGHT_CM_VAL', 'WEIGHT_KG_VAL', 'BODY_REVIEW_DISCLOSURE_CD', 'USUAL_TOP_SIZE_CD', 'USUAL_BOTTOM_SIZE_CD', 'USUAL_WAIST_SIZE_CD', 'USUAL_SHOE_SIZE_CD', 'TOP_SIZE_ADJUSTMENT_VAL', 'BOTTOM_SIZE_ADJUSTMENT_VAL']
_m = next(t for t in T if t['t'] == 'MBR_MEMBER')
_by = {c[0]: c for c in _m['cols']}
_m['cols'] = [c for c in _m['cols'] if c[0] not in _ELIG + _SETG]
_un = lambda c: c[:7] + (_re.sub(r'\s*\[확정[^\]]*\]', '', c[7]),)
_ck = [x for x in _m['check'] if x.startswith(('`EMPLOYEE_YN', '`QUALIFICATION_'))]
_m['check'] = [x for x in _m['check'] if x not in _ck]
assert len(_ck) == 6
def _pk(ko, en): return ('MEMBER_ID', ko, en, ID, 'N', '', 'PK, FK → `MBR_MEMBER`', '회원 PK를 그대로 PK로 쓴다. 회원 1명당 1행이 구조로 보장된다 (C-168 C). 2차부터 가입할 때 회원 행과 같은 트랜잭션에서 만들고, 2차를 열 때 1차 회원 몫을 한 번에 만든다 (C-171 A).')
T.append(dict(
 t='MBR_MEMBER_ELIGIBILITY', ko='회원 자격·이용 제한·구매 실적 (회원과 1:1)', en='Member Eligibility, Restrictions and Purchase Statistics (1:1 with Member)',
 desc=('관리자·배치가 고치는 회원 단위 값: 임직원·인플루언서 특수 자격, 기능별 제재 캐시, 구매 실적 캐시. 로그인이 고치는 회원 행과 잠금이 겹치지 않게 회원 테이블에서 떼어 냈다 (C-168 C, 지시 규칙 5 예외). '
       '행은 회원마다 항상 있다 (C-171 A). 회원 유형 코드와 수동 지정 VIP 사유·만료일은 짝 CHECK 때문에 회원 테이블에 남겼다 (C-169 재확인 A).'),
 basis='11, 12, 15, 32, C-168~C-173', pk='회원 PK 공유 (`MEMBER_ID`가 PK 겸 FK, AUTO_INCREMENT 없음, C-168 C)', cache='-',
 delete='물리 삭제 없음. 탈퇴 확정 때 특수 자격의 개인 식별 값(임직원 회사 이메일 해시, 인플루언서 SNS 채널·주소·팔로워 수, 반려·해제 사유)을 NULL로 바꾸고 제재·실적 캐시는 통계용으로 남긴다 (C-172 A, 28-1). '
        'CHECK에 걸리지 않게 자격을 그룹째 정리한다: 임직원은 `EMPLOYEE_YN`을 N으로 바꾸고 인증 일시·재인증 기한·회사 이메일 해시를 비우며, 특수 자격은 신청 유형·승인 상태·신청 일시와 승인·반려·해제 값, SNS 값을 함께 비운다(C-99의 함께 NULL). CHECK는 그대로 (C-186 A)',
 part='없음', keep='회원 행과 함께 유지 (개인 식별 값은 탈퇴 확정 때 NULL, C-172 A). 개인정보 보유 공통 컬럼은 두지 않는다 (C-172 A)', ldel=False, pii=False,
 cols=[_pk('자격·실적 대상 회원 식별 번호', 'Member Identifier')] + [_un(_by[c]) for c in _ELIG],
 idx=['UK `UK_MBR_MEMBER_ELIGIBILITY_EMPLOYEE_COMPANY_EMAIL_HASH` (C-39)', 'IX `IX_MBR_MEMBER_ELIGIBILITY_QUALIFICATION_APPROVER_ADMIN_USER_ID` (FK 인덱스, C-45)'],
 check=_ck,
))
T.append(dict(
 t='MBR_MEMBER_SETTING', ko='회원 개인 설정 (회원과 1:1)', en='Member Personal Settings (1:1 with Member)',
 desc=('회원이 고치는 설정과 결제 보조 값: 결제 비밀번호·결제 실패 횟수·저장 결제수단·현금영수증 기본값, 환불 계좌, 알림 수신·개인화 거부, 체형·평소 사이즈. 회원 테이블에서 떼어 냈다 (C-168 C, 지시 규칙 5 예외, 선행 결정 15-3-3 변경). '
       '행은 회원마다 항상 있고 알림 여부 등의 기본값은 DB 기본값이 보장한다 (C-171 A).'),
 basis='15-3-3, 18, 24, 41, 43, 44, 46, C-168~C-173', pk='회원 PK 공유 (`MEMBER_ID`가 PK 겸 FK, AUTO_INCREMENT 없음, C-168 C)', cache='-',
 delete='탈퇴 신청 즉시 결제 관련 값(결제 비밀번호, 현금영수증 기본값, 환불 계좌)을 NULL로 바꾸고(47-2 B), 탈퇴 확정 때 행을 물리 삭제한다 (C-172 A, 28-4 보완)',
 part='없음', keep='탈퇴 확정 때 행 삭제 (C-172 A). 개인정보 보유 공통 컬럼은 두지 않는다', ldel=False, pii=False,
 cols=[_pk('설정 소유 회원 식별 번호', 'Member Identifier')] + [_un(_by[c]) for c in _SETG],
 idx=['IX `IX_MBR_MEMBER_SETTING_LAST_SAVED_PAYMENT_METHOD_ID` (FK 인덱스, C-45)'],
 check=[],
))

# ---------------------------------------------------------------- C-188 B (2026-12-02): 회원 테이블을 기본·상세 2개로 나눔
# 연락처·프로필 13, 로그인·인증 기록 6, 최근 결제수단 1을 상세로 옮긴다. 정의는 위 MBR_MEMBER 자리에 두고 여기서 옮긴다. 확정 표시는 비운다 (C-192 B).
_DETL = ['MEMBER_NAME_BIRTH_DATE_HASH', 'BIRTH_MONTH_DAY_VAL', 'MOBILE_PHONE_NUMBER_ENC', 'MOBILE_PHONE_NUMBER_HASH', 'MEMBER_NAME_MOBILE_PHONE_NUMBER_LAST_FOUR_DIGITS_HASH',
         'MOBILE_CARRIER_CD', 'EMAIL_ENC', 'EMAIL_HASH', 'DEFAULT_DELIVERY_ADDRESS_ID', 'GENDER_CD', 'FOREIGNER_YN', 'NICKNAME_NM', 'HASH_KEY_VER',
         'LAST_LOGIN_AT', 'LAST_LOGIN_CHANNEL_CD', 'EMAIL_VERIFIED_YN', 'EMAIL_VERIFIED_AT', 'LAST_IDENTITY_VERIFIED_AT', 'IDENTITY_REVERIFICATION_REQUIRED_YN',
         'LAST_PAYMENT_METHOD_CD']
_by = {c[0]: c for c in _m['cols']}
_m['cols'] = [c for c in _m['cols'] if c[0] not in _DETL]
assert len(_DETL) == 20 and len(_m['cols']) == 38
_m['desc'] = ('회원 1명당 1행. 계정 상태, 본인인증 결과(CI 해시·실명·생년월일), 최근 이용 일시, 휴면·탈퇴, 등급, 회원 유형을 담는다. 탈퇴하면 행은 남기고 개인정보를 NULL로 바꾼다 (27-5). '
              '특수 자격·제재 캐시·구매 실적은 `MBR_MEMBER_ELIGIBILITY`, 결제 설정·환불 계좌·알림·체형은 `MBR_MEMBER_SETTING`(둘 다 회원과 1:1, 2차)으로 나눴다 (C-168 C, 업무 컬럼 114 → 58). '
              '연락처·프로필, 로그인·인증 기록, 최근 결제수단 유형은 `MBR_MEMBER_DETAIL`(회원과 1:1, 1차)로 나눴다 (C-188 B, 업무 컬럼 58 → 38). 상태별 CHECK가 쓰는 실명·생년월일·CI 해시·최근 이용 일시는 이 테이블에 남았다.')
_m['delete'] = '상태 코드 (`WITHDRAWN`) + 개인정보 NULL. 물리 삭제 없음. 같은 트랜잭션에서 상세 행(`MBR_MEMBER_DETAIL`)을 지운다 (C-189 B)'
_m['keep'] = _m['keep'].replace('개인정보는 탈퇴 시 NULL,', '개인정보는 탈퇴 시 NULL(연락처·프로필은 상세 행째 삭제, C-189 B),', 1)
assert 'C-189 B' in _m['keep']
_m['idx'] = ['UK `UK_MBR_MEMBER_MEMBER_NO`, `UK_MBR_MEMBER_CI_HASH`, `UK_MBR_MEMBER_ANALYTICS_IDENTIFIER_VAL` (이메일·휴대폰·닉네임 UK는 상세로 옮김, C-188 B)',
             'IX `IX_MBR_MEMBER_MEMBER_NM` (활동 회원 이름 부분 검색, C-77)', 'IX `IX_MBR_MEMBER_REJOIN_CHECK_CI_HASH` (재가입 신규 혜택 제한 판정, C-100 C)',
             'IX `IX_MBR_MEMBER_GRADE_ID`, `IX_MBR_MEMBER_LAST_ACTIVITY_AT` (휴면 배치, C-30), `IX_MBR_MEMBER_MEMBER_STATUS_CD`, `IX_MBR_MEMBER_WITHDRAWAL_SCHEDULED_AT` (탈퇴 확정 배치, C-127 A)',
             'IX `IX_MBR_MEMBER_WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID` (FK 인덱스, C-131 A)',
             'IX `IX_MBR_MEMBER_JOINED_AT` (관리자 회원 목록의 가입일 기간 조건과 가입일 순 정렬. InnoDB가 PK를 뒤에 붙여 (가입 일시, 회원 ID) 순서가 된다, 구현 IM-991 A)']
_old = '상태가 `WITHDRAWN`이면 `EMAIL_HASH`, `MOBILE_PHONE_NUMBER_HASH`, `CI_HASH`는 NULL (`CI_HASH`는 C-100 C). 조건 컬럼인 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다'
_ev = '`EMAIL_VERIFIED_YN = Y`이면 `EMAIL_VERIFIED_AT` NOT NULL (C-29)'
assert _m['check'].count(_old) == 1 and _m['check'].count(_ev) == 1
_m['check'] = [('상태가 `WITHDRAWN`이면 `CI_HASH` NULL (C-100 C). 조건 컬럼인 상태 코드가 NOT NULL이라 NULL로 통과하지 않는다. '
                '이메일·휴대폰 해시는 C-188 B로 `MBR_MEMBER_DETAIL`로 옮겨 이 CHECK에서 뺐다. 탈퇴 회원에게 상세 행이 없다는 조건은 탈퇴 확정 트랜잭션과 매일 검증 배치가 지킨다 (C-190 A)')
               if x == _old else x for x in _m['check'] if x != _ev]
T.insert(T.index(_m) + 1, dict(
 t='MBR_MEMBER_DETAIL', ko='회원 연락처·로그인 상세 (회원과 1:1)', en='Member Contact and Login Details (1:1 with Member)',
 desc=('회원의 연락처·프로필(이메일·휴대폰 암호문과 검색용 해시, 조합 검색 해시 2개, 생일 월일, 통신사, 성별, 내외국인, 닉네임, 기본 배송지, 해시 키 버전), 로그인·인증 기록, 최근 결제수단 유형. '
       '회원 테이블이 무거워 사람을 알아볼 값과 로그인 기록을 떼어 냈다 (C-188 B, 지시 규칙 5 예외). 상태별 CHECK가 쓰는 실명·생년월일·CI 해시와 등급·회원 유형은 회원 테이블에 남았다. '
       '행은 가입할 때 회원 행과 같은 트랜잭션에서 만들어 탈퇴 확정 전 회원에게는 항상 있다 (C-171 A와 같은 방식). 이메일 로그인은 이 테이블의 `EMAIL_HASH`로 회원을 찾고 회원 테이블에서 상태를 확인한다. '
       '기본 배송지 FK가 이 테이블에서 배송지를 가리키므로 회원 ↔ 배송지 순환 FK(C-47)가 없어졌다.'),
 basis='2, 4, 8, 21, 25, 30, 37, 42, C-188~C-192', pk='회원 PK 공유 (`MEMBER_ID`가 PK 겸 FK, AUTO_INCREMENT 없음, C-188 B)', cache='-',
 delete=('탈퇴 신청 즉시 최근 결제수단 유형을 NULL로 바꾸고(47-2), 탈퇴 확정 트랜잭션에서 행을 물리 삭제한다 (C-189 B). 휴면 전환 때는 분리 보관 대상 값을 `SYS_PII_ARCHIVE`(보관 사유 `DORMANT`)로 옮기고 행은 남긴다 (27-3, SY-13 A, C-258 A). '
         '탈퇴 회원에게 행이 없다는 조건은 애플리케이션 처리와 매일 검증 배치가 지킨다 (C-190 A)'),
 part='없음', keep='탈퇴 확정 때 행 삭제 (C-189 B). 개인정보 보유 공통 컬럼은 두지 않고 회원 행을 따른다 (C-172 A와 같은 방식)', ldel=False, pii=False,
 cols=[('MEMBER_ID', '회원 ID', 'Member Identifier', ID, 'N', '', 'PK, FK → `MBR_MEMBER`',
        '회원 PK를 그대로 PK로 쓴다. 회원 1명당 1행이 구조로 보장된다 (C-188 B). 가입할 때 회원 행과 같은 트랜잭션에서 만들고, 탈퇴 확정 때 지운다 (C-189 B).')]
      + [_un(_by[c]) for c in _DETL],
 idx=['UK `UK_MBR_MEMBER_DETAIL_EMAIL_HASH`, `UK_MBR_MEMBER_DETAIL_MOBILE_PHONE_NUMBER_HASH`, `UK_MBR_MEMBER_DETAIL_NICKNAME_NM` (회원 테이블에서 옮김, C-188 B)',
      'IX `IX_MBR_MEMBER_DETAIL_MEMBER_NAME_BIRTH_DATE_HASH` (관리자 이름·생년월일 검색, 휴면 회원 포함)',
      'IX `IX_MBR_MEMBER_DETAIL_MBR_NM_MOB_PHN_NUMBER_LST_4_DGT_HASH` (원래 이름 `IX_MBR_MEMBER_DETAIL_MEMBER_NAME_MOBILE_PHONE_LAST_FOUR_DIGITS_HASH`, MY-6 A) (고객센터 이름·휴대폰 뒤 4자리 검색)', 'IX `IX_MBR_MEMBER_DETAIL_BIRTH_MONTH_DAY_VAL` (생일 쿠폰)',
      ('FK `FK_MBR_MEMBER_DETAIL_DEFAULT_DELIVERY_ADDRESS_ID` (`DEFAULT_DELIVERY_ADDRESS_ID`, `MEMBER_ID`) → `MBR_DELIVERY_ADDRESS` (`DELIVERY_ADDRESS_ID`, `MEMBER_ID`), ON DELETE 없음. '
       'IX `IX_MBR_MEMBER_DETAIL_DEFAULT_DELIVERY_ADDRESS_ID` (`DEFAULT_DELIVERY_ADDRESS_ID`, `MEMBER_ID`): 복합 FK 컬럼 전체를 앞쪽에 두어 배송지 삭제 때 상세 테이블 잠금을 피한다 (C-47, C-55)')],
 check=[_ev],
))

# ---------------------------------------------------------------- C-193 B (2026-12-02): 본인인증 로그와 소셜 로그를 외부 인증 연동 로그 하나로 합침
# 이름 C-196 A, 공용 컬럼 C-197 A. 원래 두 테이블 정의는 위에 두고 여기서 합친다. 두 테이블에 확정 표시가 없어 비울 것이 없다.
_iv = next(t for t in T if t['t'] == 'MBR_IDENTITY_VERIFICATION_LOG'); _sl = next(t for t in T if t['t'] == 'MBR_SOCIAL_LOGIN_LOG')
_ivc = {c[0]: c for c in _iv['cols']}; _slc = {c[0]: c for c in _sl['cols']}
def _md(c, nl=None, df=None, ck=None, add=''):
    return (c[0], c[1], c[2], c[3], c[4] if nl is None else nl, c[5] if df is None else df, c[6] if ck is None else ck, (c[7] + ' ' + add).strip())
_IVR = '본인인증 행은 필수, 소셜 행은 NULL (유형 CHECK, C-197 A).'
_SLR = '소셜 행은 필수, 본인인증 행은 NULL (유형 CHECK, C-197 A).'
_EA = dict(
 t='MBR_EXTERNAL_IDENTITY_LOG', ko='회원 외부 신원 확인·연동 로그 (본인인증·소셜)', en='Member External Authentication Log (Identity Verification and Social Login)',
 desc=('외부 업체와 주고받은 인증 기록. 휴대폰 본인확인·간편인증 업체의 요청·결과(행 유형 `IDENTITY_VERIFICATION`, 선행 결정 13-2)와 소셜 계정 연결, 연결 해제, 제공자 토큰 폐기, 폐기 취소, 소셜 로그인 실패(행 유형 `SOCIAL_ACCOUNT_EVENT`, C-52 B)를 담는다. '
       '두 로그는 쓰고 나면 바뀌지 않고 월 파티션·1년 보관이 같아 한 테이블로 합쳤다 (C-193 B, 선행 결정 6-5 B의 업체별 전용 로그를 회원 도메인의 인증 연동 로그 하나로 넓게 적용). '
       '성공한 일반 로그인은 기록하지 않는다 (8-2 C). 가입 전·비회원 요청과 가입 전 소셜 로그인 실패는 회원 ID가 비어 있을 수 있다. 제공자 토큰 폐기 시도 횟수는 로그인 계정 행의 `PROVIDER_TOKEN_REVOCATION_ATTEMPT_CNT`로 센다 (C-194 A). 소셜 이벤트 행은 2차에 쓴다.'),
 basis='선행 6-5, 13-2, 4-2, 8-2, 28-15, C-52, C-53, C-107~C-109, C-182, C-183, C-193~C-197', pk='복합 PK (`EXTERNAL_IDENTITY_LOG_ID` `AUTO_INCREMENT`, `OCCURRED_AT`): MySQL은 파티션 키가 PK에 들어가야 한다 (C-236 A)', cache='-',
 delete='로그: 파티션 제거', part=('월 단위 `RANGE COLUMNS` 파티션 (요청·발생 일시 `OCCURRED_AT`, C-234 A). Event Scheduler 저장 프로시저가 매월 1일 3개월 뒤 파티션을 더하고 기록한 달의 말일부터 1년이 지난 파티션을 지우며(파티션 달 말일 + 1년 < 오늘, C-261 A, 배치 BT-30 A), 끝에 `MAXVALUE` 안전 파티션을 둔다 (C-237 A). '
  '파티션 테이블이라 FK를 걸지 않는다: 회원·업체 ID는 인덱스 + 애플리케이션 검사 + 매일 검증 배치 (MY-7 A, C-234 A)'), keep='기록한 달의 말일부터 1년 (28-15, 소셜 이벤트도 같음 C-53 A, 기산 C-261 A)', ldel=False, pii=False,
 cols=[
  ('EXTERNAL_IDENTITY_LOG_ID', '외부 신원 로그 ID', 'External Authentication Log Unique Identifier', ID, 'N', '', 'PK (복합 1번째)',
   '본인인증 요청 1건 또는 소셜 이벤트 1건을 식별하는 대리 키. `AUTO_INCREMENT`이고 PK 첫 컬럼이라 ID만으로 한 행을 찾는다 (C-236 A). 가입 진행 쿠키(C-183 A)와 주문 처리 기록의 본인인증 근거(주문 OC-207 C, 값 참조)가 이 값을 가리킨다 (C-193 B, 옛 `EXTERNAL_IDENTITY_LOG_ID`·`SOCIAL_LOGIN_LOG_ID`).'),
  ('EXTERNAL_IDENTITY_LOG_TYPE_CD', '외부 신원 로그 유형 코드', 'External Authentication Type Code', 'VARCHAR(30)', 'N', '', 'CK (값 목록), CK (테이블 수준)',
   '행이 본인인증 요청(`IDENTITY_VERIFICATION`)인지 소셜 연결·해제·토큰 폐기·폐기 취소·로그인 실패 이벤트(`SOCIAL_ACCOUNT_EVENT`)인지. 유형마다 쓰는 컬럼이 정해져 있고 다른 유형의 컬럼은 NULL이다 (C-193 B, C-197 A).'),
  ('MEMBER_ID', '회원 ID', 'Target Member Identifier') + _md(_ivc['MEMBER_ID'], ck='IX (FK 없음, C-234 A)', add='파티션 테이블이라 FK를 걸지 않고, 회원 존재는 애플리케이션이 검사하고 매일 검증 배치가 대조한다 (MY-7 A, C-234 A). 소셜 이벤트는 가입 전 소셜 로그인 실패처럼 회원을 특정할 수 없으면 NULL이고, 제공자 토큰 폐기 취소(C-69)는 옛 회원 ID다.')[3:],
  ('OCCURRED_AT', '요청·발생 일시', 'Requested or Occurred At', TS, 'N', 'CURRENT_TIMESTAMP(6)', 'PK (복합 2번째)', '본인인증은 업체에 요청한 시각(옛 `REQUESTED_AT`), 소셜 이벤트는 발생 시각. 파티션 키라 PK에 들어간다 (C-197 A, C-236 A).'),
  ('REQUEST_IP', '요청 IP 주소', 'Request IP Address', 'VARCHAR(45)', 'Y', '', '', '회원·고객이 요청하면 그 IP. 탈퇴 배치의 제공자 토큰 폐기처럼 서버가 요청하면 NULL (C-197 A).'),
  ('FAILURE_REASON_CN', '실패 사유', 'Failure Reason Description', 'VARCHAR(167)', 'Y', '', '', '본인인증은 업체가 준 실패 코드와 메시지(개인정보는 마스킹), 소셜 이벤트는 제공자 메시지나 우리 쪽 실패 사유(개인정보는 넣지 않음) (C-197 A).'),
  _md(_ivc['VERIFICATION_PURPOSE_CD'], nl='Y', add=_IVR), _md(_ivc['VERIFICATION_METHOD_CD'], nl='Y', add=_IVR), _md(_ivc['EXTERNAL_VENDOR_ID'], nl='Y', ck='FK 없음 (값 참조 `SYS_EXTERNAL_VENDOR`, C-234 A)', add=_IVR + ' 파티션 테이블이라 FK를 걸지 않고, 업체 존재는 애플리케이션이 검사하고 매일 검증 배치가 대조한다 (MY-7 A, C-234 A).'),
  _md(_ivc['VERIFICATION_RESULT_CD'], nl='Y', df='', add=_IVR + ' 기본값 `REQUESTED`는 소셜 행에도 들어가므로 두지 않고 애플리케이션이 요청 때 넣는다.'),
  _md(_ivc['CI_HASH']), _md(_ivc['VERIFICATION_COMPLETED_AT']),
  _md(_ivc['VERIFICATION_RESULT_USED_AT'], add='소셜 행은 결과 코드가 NULL이라 이 조건에 걸리지 않는다 (C-197 A).'),
  _md(_ivc['VENDOR_TRANSACTION_NO'], add='소셜 행은 NULL.'),
  _md(_slc['LOGIN_TYPE_CD'], nl='Y', add=_SLR), _md(_slc['EXTERNAL_ACCOUNT_IDENTIFIER_VAL'], add='본인인증 행은 NULL.'),
  _md(_slc['SOCIAL_ACCOUNT_EVENT_TYPE_CD'], nl='Y', add=_SLR), _md(_slc['SOCIAL_ACCOUNT_EVENT_RESULT_CD'], nl='Y', add=_SLR), _md(_slc['PROVIDER_ERROR_RAW_VAL'], add='본인인증 행은 NULL.'),
 ],
 idx=['IX `IX_MBR_EXTERNAL_IDENTITY_LOG_MEMBER_ID`', 'IX `IX_MBR_EXTERNAL_IDENTITY_LOG_VENDOR_TRANSACTION_NO`',
      'IX `IX_MBR_EXTERNAL_IDENTITY_LOG_EXTERNAL_ACCOUNT_IDENTIFIER_VAL` (원래 이름 `IX_MBR_EXTERNAL_AUTHENTICATION_LOG_EXTERNAL_ACCOUNT_IDENTIFIER_VAL`, MY-6 A) (`LOGIN_TYPE_CD` 포함 복합)'],
 check=[('`EXTERNAL_IDENTITY_LOG_TYPE_CD = IDENTITY_VERIFICATION`이면 `VERIFICATION_PURPOSE_CD`, `VERIFICATION_METHOD_CD`, `EXTERNAL_VENDOR_ID`, `VERIFICATION_RESULT_CD` NOT NULL이고 '
         '`LOGIN_TYPE_CD`, `EXTERNAL_ACCOUNT_IDENTIFIER_VAL`, `SOCIAL_ACCOUNT_EVENT_TYPE_CD`, `SOCIAL_ACCOUNT_EVENT_RESULT_CD`, `PROVIDER_ERROR_RAW_VAL` NULL (C-193 B, C-197 A). 유형 코드는 NOT NULL이라 NULL로 통과하지 않는다'),
        ('`EXTERNAL_IDENTITY_LOG_TYPE_CD = SOCIAL_ACCOUNT_EVENT`이면 `LOGIN_TYPE_CD`, `SOCIAL_ACCOUNT_EVENT_TYPE_CD`, `SOCIAL_ACCOUNT_EVENT_RESULT_CD` NOT NULL이고 '
         '`VERIFICATION_PURPOSE_CD`, `VERIFICATION_METHOD_CD`, `EXTERNAL_VENDOR_ID`, `VENDOR_TRANSACTION_NO`, `VERIFICATION_RESULT_CD`, `CI_HASH`, `VERIFICATION_COMPLETED_AT`, `VERIFICATION_RESULT_USED_AT` NULL (C-193 B, C-197 A)'),
        '`VERIFICATION_RESULT_CD = SUCCESS`이면 `CI_HASH`, `VERIFICATION_COMPLETED_AT` NOT NULL (C-109 A)',
        '`VERIFICATION_RESULT_CD`가 `FAILED`, `CANCELED`이면 `VERIFICATION_COMPLETED_AT` NOT NULL, `CI_HASH` NULL (C-109 A)',
        ('`VERIFICATION_RESULT_CD = REQUESTED`이면 `CI_HASH`, `VERIFICATION_COMPLETED_AT` NULL (C-109 A). 결과 코드가 NULL인 소셜 행은 위 세 CHECK를 통과하고, 본인인증 행의 결과 코드 필수는 유형 CHECK가 맡는다'),
        ('`VERIFICATION_RESULT_USED_AT` NOT NULL이면 `VERIFICATION_RESULT_CD IS NOT NULL AND VERIFICATION_RESULT_CD = SUCCESS` (C-107 A). 합친 뒤 결과 코드가 NULL일 수 있어 `IS NOT NULL AND`로 고쳐 썼다 (C-197 A, 규칙 4). `VERIFICATION_RESULT_USED_AT`이 NULL이면 통과'),
        '`LOGIN_TYPE_CD`는 `EMAIL`이 아님 (NULL인 본인인증 행은 통과)',
        '`SOCIAL_ACCOUNT_EVENT_TYPE_CD = LOGIN`이면 `SOCIAL_ACCOUNT_EVENT_RESULT_CD = FAILED` (성공한 로그인은 기록하지 않음). 이벤트 유형이 NULL인 본인인증 행은 통과',
        '`SOCIAL_ACCOUNT_EVENT_RESULT_CD = FAILED`이면 `PROVIDER_ERROR_RAW_VAL`와 `FAILURE_REASON_CN` 중 하나 이상 NOT NULL (결과가 NULL인 본인인증 행은 통과)'],
)
assert len(_EA['cols']) == 19
T[T.index(_iv)] = _EA
T.remove(_sl)
# C-194 A: 제공자 토큰 폐기 시도 횟수는 로그인 계정 행에서 센다
_la = next(t for t in T if t['t'] == 'MBR_LOGIN_ACCOUNT')
_k = [c[0] for c in _la['cols']].index('PROVIDER_REFRESH_TOKEN_ENC') + 1
_la['cols'].insert(_k, ('PROVIDER_TOKEN_REVOCATION_ATTEMPT_CNT', '제공자 토큰 폐기 시도 횟수', 'Provider Token Revocation Attempt Count', 'INT', 'N', '0', 'CK (0~3, 이메일 행은 0)',
  '탈퇴 확정·소셜 연결 해제로 시작한 제공자 토큰 폐기를 시도한 횟수. 시도할 때마다(성공·실패 모두) 1 늘리고, 성공하거나 3이 되면 결과와 관계없이 행을 지운다 (C-54 B). '
  '재연결하면 새 행이라 앞 작업의 시도가 섞이지 않는다 (C-194 A). 시도마다 결과는 외부 인증 연동 로그의 소셜 이벤트 행에도 남긴다. 연결 중인 행과 이메일 행은 0.'))
_la['check'].append('`PROVIDER_TOKEN_REVOCATION_ATTEMPT_CNT BETWEEN 0 AND 3`, `LOGIN_TYPE_CD = EMAIL`이면 `PROVIDER_TOKEN_REVOCATION_ATTEMPT_CNT = 0` (C-194 A). 시도 횟수는 NOT NULL이라 NULL로 통과하지 않는다')
_la['desc'] = _la['desc'].replace('소셜 행은 제공자 토큰 폐기를 총 3회까지 시도한 뒤 지운다 (C-54).', '소셜 행은 제공자 토큰 폐기를 총 3회까지 시도한 뒤 지운다 (C-54). 시도 횟수는 이 행이 센다 (C-194 A).')
assert 'C-194 A' in _la['desc']

# C-205 A (2026-12-02): 리프레시 토큰과 로그인 기기를 한 테이블(행 유형 DEVICE / REFRESH_TOKEN)로 합침. 원래 정의는 위 자리에 두고 여기서 옮긴다.
_rt = next(t for t in T if t['t'] == 'MBR_REFRESH_TOKEN'); _dv = next(t for t in T if t['t'] == 'MBR_DEVICE')
_rtc = {c[0]: c for c in _rt['cols']}; _dvc = {c[0]: c for c in _dv['cols']}
_DVR = '기기 행은 필수, 토큰 행은 NULL (유형 CHECK, C-208 A).'
_TKR = '토큰 행은 필수, 기기 행은 NULL (유형 CHECK, C-208 A).'
_DVO = '토큰 행은 NULL (유형 CHECK).'
_TKO = '기기 행은 NULL (유형 CHECK).'
_DS = dict(
 t='MBR_DEVICE_SESSION', ko='회원 로그인 기기 및 세션 토큰', en='Member Login Device and Session Token',
 desc=('앱·PC·모바일 웹으로 로그인한 기기마다 기기 행(`DEVICE`) 1행을 두고, 그 기기에서 최초 발급하거나 순환 재발급한 리프레시 토큰마다 토큰 행(`REFRESH_TOKEN`) 1행을 둔다 (7-1 B, 7-2 A, 9-1 B, 9-2 B). '
       '토큰 행은 같은 테이블의 같은 회원 기기 행을 자기 참조 복합 FK로 가리킨다 (C-110 A를 C-207 A로 옮김). 기기 행에는 앱 푸시 토큰, OS 알림 허용 여부, 앱 생체 인증 공개 키를 담는다. '
       '재발급마다 새 토큰 행을 만들고 이전 행은 사용 처리하며, 이미 쓴 토큰이 다시 오면 같은 계열을 모두 폐기한다 (7-3 B, C-111 B). '
       '탈퇴를 신청하면 같은 트랜잭션에서 신청한 기기를 뺀 다른 기기의 토큰 계열을 모두 폐기하고(사유 `WITHDRAWAL_REQUESTED`), 재발급 때 회원 상태를 읽어 탈퇴 유예이면 탈퇴 처리 상태 조회·철회 권한만 준다 (C-184 A). '
       '2026-12-02 이전에는 리프레시 토큰 `MBR_REFRESH_TOKEN`과 기기 `MBR_DEVICE`의 두 테이블이었다 (C-205 A).'),
 basis='7, 9, 41-3, 선행 결정 9·10, 컬럼 검토 C-110~C-113, C-119, C-184, C-205~C-209', pk='대리 PK `AUTO_INCREMENT`', cache='-',
 delete=('토큰 행: 계열 단위로 나눠 DELETE. 계열의 모든 행이 만료되거나 폐기된 뒤 정책값(`REFRESH_TOKEN_FAMILY_RETENTION_PERIOD`, 일)이 지나면 그 계열을 함께 지운다 (선행 결정 11-5, C-113 A). 지우는 작업은 1차 보관 정리 `MBR_RETENTION_PURGE`(DB 이벤트, C-305 C, 배치 BT-78 A). '
         '기기 행: 물리 삭제(회원 소유 목록). 웹 기기 행은 남은 토큰 행이 없을 때만 같은 작업 `MBR_RETENTION_PURGE`가 지운다 (C-305 C). 탈퇴 때는 토큰 행을 먼저, 기기 행을 나중에 지운다(자기 참조 FK에 ON DELETE 없음, 28-4, C-119 C)'),
 part='없음', keep='토큰 행은 계열 전체가 끝난 뒤 정책값 일수 (C-113 A), 기기 행은 -', ldel=False, pii=False,
 cols=[
  ('DEVICE_SESSION_ID', '기기·세션 ID', 'Member Device Session Row Unique Identifier', ID, 'N', '', 'PK, 복합 UK',
   '기기 행 1개 또는 토큰 행 1개를 식별하는 대리 키 (C-206 A, 옛 `DEVICE_ID`·`REFRESH_TOKEN_ID`).'),
  ('DEVICE_SESSION_TYPE_CD', '기기·세션 유형 코드', 'Device Session Row Type Code', 'VARCHAR(20)', 'N', '', 'CK (값 목록), CK (테이블 수준), 복합 UK',
   '행이 로그인 기기(`DEVICE`)인지 리프레시 토큰(`REFRESH_TOKEN`)인지. 유형마다 쓰는 컬럼이 정해져 있고 다른 유형의 컬럼은 NULL이다 (C-205 A, C-208 A).'),
  _md(('MEMBER_ID', '회원 ID') + _rtc['MEMBER_ID'][2:], ck='FK → `MBR_MEMBER`, 복합 UK, 복합 FK', add='기기 행과 토큰 행 모두 필수. 토큰 행의 회원은 부모 기기 행의 회원과 같아야 한다(자기 참조 복합 FK, C-110 A, C-207 A).'),
  ('PARENT_DEVICE_SESSION_ID', '토큰 발급 기기 ID', 'Issuing Device Row Identifier', ID, 'Y', '', 'FK → `MBR_DEVICE_SESSION` (자기 참조 복합 FK), CK (테이블 수준)',
   '토큰 행이 발급된 기기 행. 기기별 로그아웃에 쓴다. (`PARENT_DEVICE_SESSION_ID`, `MEMBER_ID`, `PARENT_DEVICE_SESSION_TYPE_CD`)로 같은 테이블의 (행 번호, 회원 ID, 행 유형) UK를 참조해, 다른 회원의 기기나 다른 토큰 행을 부모로 가리키는 것을 DB가 막는다 (C-110 A, C-207 A). '
   'ON DELETE는 걸지 않는다. 기기 행은 남은 토큰 행이 없을 때만 지운다 (C-119 C). ' + _TKR + ' 기기 행은 FK 컬럼이 NULL이라 FK 검사를 받지 않는다. 옛 `MBR_REFRESH_TOKEN.DEVICE_ID`.'),
  ('PARENT_DEVICE_SESSION_TYPE_CD', '토큰 발급 기기 유형 코드', 'Issuing Device Row Type Code', 'VARCHAR(20)', 'Y', '', 'CK (= DEVICE), CK (테이블 수준), 복합 FK',
   '자기 참조 복합 FK가 부모를 기기 행으로만 고르게 하는 값. 토큰 행은 언제나 `DEVICE`, 기기 행은 NULL (C-207 A). 값 목록은 행 유형 코드 `DEVICE_SESSION_TYPE_CD`와 같은 그룹이고, 값 목록 CK를 함께 고친다.'),
  _md(_dvc['DEVICE_IDENTIFIER_VAL'], nl='Y', ck='UK (회원별), CK (테이블 수준)', add=_DVR),
  _md(_dvc['SALES_CHANNEL_CD'], nl='Y', ck='CK (PC/MOBILE_WEB/APP), CK (테이블 수준)', add=_DVR),
  _md(_rtc['REFRESH_TOKEN_HASH'], nl='Y', ck='UK, CK (테이블 수준)', add=_TKR + ' 단일 컬럼 UK라 기기 행의 NULL끼리는 부딪히지 않는다.'),
  _md(_rtc['REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL'], nl='Y', ck='CK (테이블 수준)', add=_TKR),
  _md(_rtc['REFRESH_TOKEN_ISSUED_AT'], nl='Y', df='', ck='CK (테이블 수준)', add=_TKR + ' 기본값 `CURRENT_TIMESTAMP(6)`는 기기 행에도 들어가므로 두지 않고 애플리케이션이 발급 때 넣는다 (C-208 A).'),
  _md(_rtc['REFRESH_TOKEN_EXPIRES_AT'], nl='Y', ck='CK (테이블 수준)', add=_TKR),
  _md(_rtc['REFRESH_TOKEN_ISSUED_IP'], add=_TKO),
  _md(_rtc['REFRESH_TOKEN_ROTATED_AT'], ck='CK (테이블 수준)', add=_TKO),
  _md(_rtc['REFRESH_TOKEN_REVOKED_AT'], ck='CK (테이블 수준)', add=_TKO),
  _md(_rtc['REFRESH_TOKEN_REVOCATION_REASON_CD'], ck='CK (값 목록), CK (테이블 수준)', add=_TKO),
  _md(_dvc['LAST_ACCESSED_AT'], nl='Y', df='', ck='CK (테이블 수준)', add=_DVR + ' 기본값 `CURRENT_TIMESTAMP(6)`는 토큰 행에도 들어가므로 두지 않고 애플리케이션이 넣는다 (C-208 A).'),
  _md(_dvc['OS_CD'], add=_DVO), _md(_dvc['OS_VER'], add=_DVO), _md(_dvc['APP_VER'], add=_DVO),
  _md(_dvc['PUSH_TOKEN_VAL'], add=_DVO),
  _md(_dvc['OS_NOTIFICATION_ALLOWED_YN'], nl='Y', df='', ck='CK (Y/N), CK (테이블 수준)', add=_DVR + ' 기본값 N은 토큰 행에도 들어가므로 두지 않고 애플리케이션이 기기 행을 만들 때 넣는다 (C-208 A).'),
  _md(_dvc['BIOMETRIC_REGISTERED_YN'], nl='Y', df='', ck='CK (Y/N), CK (테이블 수준)', add=_DVR + ' 기본값 N은 두지 않는다 (C-208 A).'),
  _md(_dvc['BIOMETRIC_PUBLIC_KEY_VAL'], add=_DVO), _md(_dvc['BIOMETRIC_REGISTERED_AT'], add=_DVO),
 ],
 idx=['UK `UK_MBR_DEVICE_SESSION_DVC_SESS_ID_MBR_ID_DVC_SESS_TP_CD` (원래 이름 `UK_MBR_DEVICE_SESSION_DEVICE_SESSION_ID_MEMBER_ID_DEVICE_SESSION_TYPE_CD`, MY-6 A) (`DEVICE_SESSION_ID`, `MEMBER_ID`, `DEVICE_SESSION_TYPE_CD`): 자기 참조 복합 FK의 참조 대상 (C-110 A, C-207 A)',
      'FK `FK_MBR_DEVICE_SESSION_PARENT_DEVICE_SESSION_ID` (`PARENT_DEVICE_SESSION_ID`, `MEMBER_ID`, `PARENT_DEVICE_SESSION_TYPE_CD`) → `MBR_DEVICE_SESSION` (`DEVICE_SESSION_ID`, `MEMBER_ID`, `DEVICE_SESSION_TYPE_CD`), ON DELETE 없음. IX `IX_MBR_DEVICE_SESSION_PARENT_DEVICE_SESSION_ID`: 복합 FK 컬럼 전체 (기기별 로그아웃)',
      ('UK `UK_MBR_DEVICE_SESSION_MEMBER_ID_DEVICE_IDENTIFIER_VAL` (`MEMBER_ID`, `DEVICE_IDENTIFIER_VAL`): 회원별 기기 식별 값은 기기 행에서만 유일. '
       '토큰 행은 유형 CHECK로 기기 식별 값이 NULL이라 MySQL UK가 중복으로 보지 않는다 (C-205 A, C-232 A로 함수 UK를 일반 UK로)'),
      'UK `UK_MBR_DEVICE_SESSION_REFRESH_TOKEN_HASH`', 'IX `IX_MBR_DEVICE_SESSION_REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL` (재사용 감지 일괄 폐기, 계열 단위 정리 배치, C-113 A)',
      'IX `IX_MBR_DEVICE_SESSION_MEMBER_ID`', 'IX `IX_MBR_DEVICE_SESSION_REFRESH_TOKEN_EXPIRES_AT` (토큰 정리 배치)', 'IX `IX_MBR_DEVICE_SESSION_LAST_ACCESSED_AT` (기기 정리 배치)'],
 check=[('`DEVICE_SESSION_TYPE_CD = DEVICE`이면 `DEVICE_IDENTIFIER_VAL`, `SALES_CHANNEL_CD`, `LAST_ACCESSED_AT`, `OS_NOTIFICATION_ALLOWED_YN`, `BIOMETRIC_REGISTERED_YN` NOT NULL이고 '
         '`PARENT_DEVICE_SESSION_ID`, `PARENT_DEVICE_SESSION_TYPE_CD`, `REFRESH_TOKEN_HASH`, `REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL`, `REFRESH_TOKEN_ISSUED_AT`, `REFRESH_TOKEN_EXPIRES_AT`, `REFRESH_TOKEN_ISSUED_IP`, `REFRESH_TOKEN_ROTATED_AT`, `REFRESH_TOKEN_REVOKED_AT`, `REFRESH_TOKEN_REVOCATION_REASON_CD` NULL (C-205 A, C-208 A). 유형 코드는 NOT NULL이라 NULL로 통과하지 않는다'),
        ('`DEVICE_SESSION_TYPE_CD = REFRESH_TOKEN`이면 `PARENT_DEVICE_SESSION_ID`, `PARENT_DEVICE_SESSION_TYPE_CD`, `REFRESH_TOKEN_HASH`, `REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL`, `REFRESH_TOKEN_ISSUED_AT`, `REFRESH_TOKEN_EXPIRES_AT` NOT NULL이고 '
         '`DEVICE_IDENTIFIER_VAL`, `SALES_CHANNEL_CD`, `LAST_ACCESSED_AT`, `OS_CD`, `OS_VER`, `APP_VER`, `PUSH_TOKEN_VAL`, `OS_NOTIFICATION_ALLOWED_YN`, `BIOMETRIC_REGISTERED_YN`, `BIOMETRIC_PUBLIC_KEY_VAL`, `BIOMETRIC_REGISTERED_AT` NULL (C-205 A, C-208 A)'),
        '`PARENT_DEVICE_SESSION_TYPE_CD`는 NULL이거나 `DEVICE` (C-207 A)',
        '`REFRESH_TOKEN_REVOKED_AT`이 있으면 `REFRESH_TOKEN_REVOCATION_REASON_CD` 필수 (`REFRESH_TOKEN_REVOKED_AT`이 NULL이면 통과)',
        ('`REFRESH_TOKEN_EXPIRES_AT > REFRESH_TOKEN_ISSUED_AT` (C-112 A). 합친 뒤 두 컬럼이 NULL 허용이라 기기 행(둘 다 NULL)은 UNKNOWN으로 통과하고, 토큰 행은 유형 CHECK가 두 값을 필수로 막는다 (규칙 4)'),
        '`REFRESH_TOKEN_ROTATED_AT IS NULL OR REFRESH_TOKEN_ROTATED_AT >= REFRESH_TOKEN_ISSUED_AT` (회전 전 NULL은 통과, C-112 A)',
        '`BIOMETRIC_REGISTERED_YN = Y`이면 공개 키 필수 (N이거나 NULL인 토큰 행은 통과)'],
)
assert len(_DS['cols']) == 24
T[T.index(_rt)] = _DS
T.remove(_dv)

# 초기 데이터 (C-163 A, 값은 운영 정책 [가정], 2026-11-23 등급 정책 초안 PDF): 표 아래에 그린다
# 확정 테이블에 나중에 더한 인덱스·제약 행: 행 문구에 이 표시가 있으면 1차 확정 칸을 비운다 (2026-12-05 C-246 A)
P1_UNCONFIRMED_TABLES = {'MBR_JOIN_ATTRIBUTION', 'MBR_MEMBER_GRADE_CHANGE_HIST', 'MBR_SAVED_PAYMENT_METHOD', 'MBR_DELIVERY_ADDRESS'}  # 2026-12-11 C-288 A: 1차 확정(2026-12-03) 뒤 1차로 당긴 테이블은 확정 칸을 비움 (등급 변경 이력은 2026-12-17 C-302 A)
UNCONFIRMED_X = {'IM-991 A'}  # 2026-12-22 구현 IM-991 A 가입일 인덱스는 1차 확정 뒤 더한 행이라 확정 칸 비움. 그전: 2026-12-05 C-257 A로 C-246 A 행 2개를 확정 (전에는 {'C-246 A'})
P1_UNCONFIRMED_VALS = {('MBR_DEVICE_SESSION', 'REFRESH_TOKEN_REVOCATION_REASON_CD', 'PASSWORD_RESET'), ('MBR_EXTERNAL_IDENTITY_LOG', 'EXTERNAL_IDENTITY_LOG_TYPE_CD', 'SOCIAL_ACCOUNT_EVENT')}  # 2026-12-20 C-309 A: 소셜 이벤트 값이 1차가 됨
SEED = {'MBR_GRADE': ('초기 데이터 5행 (C-163 A). 값은 운영 정책이라 [가정]이고 재무와 맞춰 바꾼다. 적용 시작일은 운영 시작일. 생일 쿠폰은 실버 이상 10% 쿠폰 정책, 쿠폰팩 구성은 프로모션 도메인.',
  ['GRADE_CD', 'GRADE_NM', 'GRADE_ORDER_SN', 'MIN_PURCHASE_CONFIRMED_AMT', 'DISCOUNT_RT', 'POINT_EARN_RT', 'FREE_DELIVERY_YN', 'MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT', 'EARLY_ACCESS_YN', '월 쿠폰팩 구성 (참고)'],
  [['WELCOME', '웰컴', '1', '0', '0.00', '0.50', 'N', '0', 'N', '5% 1장'],
   ['SILVER', '실버', '2', '100000', '0.00', '1.00', 'N', '0', 'N', '5% 2장'],
   ['GOLD', '골드', '3', '300000', '1.00', '1.50', 'N', '1', 'N', '5% 2장, 7% 1장'],
   ['PLATINUM', '플래티넘', '4', '700000', '2.00', '2.00', 'Y', '2', 'N', '5% 2장, 7% 1장, 10% 1장'],
   ['BLACK', '블랙', '5', '1500000', '3.00', '3.00', 'Y', 'NULL (무제한)', 'Y', '5% 2장, 7% 2장, 10% 1장']]),
 'MBR_TAG': ('초기 데이터 8행 (C-222 B, C-223 A). 붙이는 기준의 숫자는 운영 정책이라 [가정]이고 마케팅과 맞춰 바꾼다. 기준 문장은 `TAG_DESC`에 넣는다. 운영 중 태그 추가는 관리자 화면에서 한다 (11-5 B).',
  ['TAG_CD', 'TAG_NM', 'TAG_DESC', '쓰는 곳 (참고)'],
  [['OUTER_LOVER', '아우터 선호', '최근 12개월 아우터 구매 확정 2회 이상', '시즌 아우터 신상 알림'],
   ['SALE_HUNTER', '할인 반응', '최근 12개월 구매 확정 3건 이상, 그중 할인 상품 금액 비율 70% 이상', '시즌오프·쿠폰 알림'],
   ['NEW_ARRIVAL_FAN', '신상 반응', '최근 12개월 출시 14일 안 상품 구매 3회 이상', '신상 선공개 알림'],
   ['HIGH_RETURN', '반품 잦음', '최근 12개월 주문 상품 5개 이상, 반품률 50% 이상', '무료 반품 프로모션 대상에서 빼기'],
   ['CHURN_RISK', '이탈 위험', '이전 12개월 구매 2회 이상인데 마지막 구매 뒤 180일 경과', '재방문 쿠폰'],
   ['COORDI_BUYER', '코디 구매', '한 주문에 상의·하의를 함께 산 주문 2건 이상', '코디 기획전 알림'],
   ['GRADE_UP_NEAR', '승급 임박', '다음 등급 기준 금액까지 10% 이내', '승급 유도 쿠폰'],
   ['APP_MAIN', '앱 주 사용', '최근 90일 주문의 70% 이상이 앱', '앱 푸시 우선 발송']])}
# 마스터 행 값의 영문명 (정의서 └ 값 행에 쓴다, C-221 A·C-223 A)
SEED_EN = {'MBR_TAG': {'OUTER_LOVER': 'Outerwear Lover', 'SALE_HUNTER': 'Sale Responsive', 'NEW_ARRIVAL_FAN': 'New Arrival Fan', 'HIGH_RETURN': 'Frequent Returner',
                       'CHURN_RISK': 'Churn Risk', 'COORDI_BUYER': 'Coordinated Set Buyer', 'GRADE_UP_NEAR': 'Near Grade Upgrade', 'APP_MAIN': 'App-Primary Shopper'}}

CODES = {
 'JOIN_AGE_GROUP_CD': [('AGE_14_19','14~19세','Age 14 to 19','만 14세 미만은 가입 불가 (13) [확정 2026-11-22]',1),('AGE_20_24','20~24세','Age 20 to 24','[확정 2026-11-22]',2),('AGE_25_29','25~29세','Age 25 to 29','[확정 2026-11-22]',3),('AGE_30_34','30~34세','Age 30 to 34','[확정 2026-11-22]',4),('AGE_35_39','35~39세','Age 35 to 39','[확정 2026-11-22]',5),('AGE_40_44','40~44세','Age 40 to 44','[확정 2026-11-22]',6),('AGE_45_49','45~49세','Age 45 to 49','[확정 2026-11-22]',7),('AGE_50_54','50~54세','Age 50 to 54','[확정 2026-11-22]',8),('AGE_55_59','55~59세','Age 55 to 59','[확정 2026-11-22]',9),('AGE_60_64','60~64세','Age 60 to 64','[확정 2026-11-22]',10),('AGE_65_OVER','65세 이상','Age 65 and Over','[확정 2026-11-22]',11)],
 'MOBILE_CARRIER_CD': [('SKT','SK텔레콤','SK Telecom','[확정 2026-11-22]',1),('KT','KT','KT','[확정 2026-11-22]',2),('LG_UPLUS','LG유플러스','LG U+','[확정 2026-11-22]',3),('SKT_MVNO','SKT 알뜰폰','SKT MVNO','SKT 망을 빌려 쓰는 알뜰폰 [확정 2026-11-22]',4),('KT_MVNO','KT 알뜰폰','KT MVNO','KT 망을 빌려 쓰는 알뜰폰 [확정 2026-11-22]',5),('LG_UPLUS_MVNO','LG유플러스 알뜰폰','LG U+ MVNO','LG유플러스 망을 빌려 쓰는 알뜰폰 [확정 2026-11-22]',6)],
 'MEMBER_STATUS_CD': [('ACTIVE','정상','Active','정상 이용 [확정 2026-11-22]',1),('DORMANT','휴면','Dormant','1년 미접속, 이름·연락처 분리 보관. 전체 정지 중이어도 휴면이 우선 [확정 2026-11-22]',2),('WITHDRAWAL_PENDING','탈퇴 유예','Withdrawal Pending','신청 후 7일, 철회 가능 [확정 2026-11-22]',3),('WITHDRAWN','탈퇴','Withdrawn','비식별화 완료 [확정 2026-11-22]',4),('MERGED','병합됨','Merged','다른 계정에 흡수. CI 도입 전 중복·기존 회원 이관·계열몰 통합에 대비해 유지 [확정 2026-11-22]',5),('SUSPENDED','정지','Suspended','모든 기능 정지. `MBR_SANCTION`의 전체 정지(`ACCOUNT_SUSPENSION`) 행이 유효할 때의 결과 상태. 휴면 해제 때 정지가 유효하면 이 상태로 복귀 [확정 2026-11-22]',6)],
 'GENDER_CD': [('MALE','남성','Male','[확정 2026-11-22]',1),('FEMALE','여성','Female','[확정 2026-11-22]',2)],
 'MEMBER_TYPE_CD': [('GENERAL','일반','General','',1),('INFLUENCER','인플루언서·앰배서더','Influencer','협찬·전용 할인',2),('VIP_MANUAL','수동 지정 VIP','Manual VIP','등급과 별개의 혜택 체계를 받는 별도 회원군(셀럽, 주요 거래처 등), 관리자 지정. 사유·만료일 기록 (35-4, C-36, C-37)',3)],
 'INFLUENCER_SNS_CHANNEL_CD': [('INSTAGRAM','인스타그램','Instagram','',1),('YOUTUBE','유튜브','YouTube','',2),('TIKTOK','틱톡','TikTok','',3),('BLOG','블로그','Blog','네이버 블로그 등',4),('OTHER','기타','Other','위 채널이 아닌 경우',5)],
 'QUALIFICATION_APPLICATION_TYPE_CD': [('INFLUENCER','인플루언서 자격','Influencer','',1)],  # 2026-11-23 C-41: EMPLOYEE 값 삭제 (임직원은 신청 흐름 없음)
 'QUALIFICATION_APPROVAL_STATUS_CD': [('APPLIED','신청','Applied','',1),('APPROVED','승인','Approved','',2),('REJECTED','반려','Rejected','',3),('EXPIRED','만료','Expired','만료일이 지나 배치가 바꿈',4),('REVOKED','해제','Revoked','승인 뒤 만료일 전에 관리자가 계약을 끊음 (C-43)',5),('CANCELED','신청 취소','Canceled','심사 전에 회원이 신청을 취소 (C-43)',6)],
 'LAST_LOGIN_CHANNEL_CD / JOIN_CHANNEL_CD / SALES_CHANNEL_CD': [('PC','PC','PC','[확정 2026-11-23]',1),('MOBILE_WEB','모바일 웹','Mobile Web','[확정 2026-11-23]',2),('APP','앱','App','[확정 2026-11-23]',3)],
 'BODY_REVIEW_DISCLOSURE_CD': [('PUBLIC','정확한 수치 공개','Public','',1),('RANGE','구간으로 공개','Range','기본값',2),('PRIVATE','비공개','Private','',3)],
 'REFUND_ACCOUNT_VERIFICATION_RESULT_CD': [('VERIFIED','인증 성공','Verified','',1),('FAILED','인증 실패','Failed','',2),('REVERIFICATION_REQUIRED','재인증 필요','Reverification Required','개명 재인증으로 예금주 이름이 바뀌었을 수 있어 다음 환불·출금 전에 다시 인증 (C-17)',3)],
 'CASH_RECEIPT_PURPOSE_CD': [('INCOME_DEDUCTION','소득공제','Income Deduction','',1),('EXPENSE_PROOF','지출증빙','Expense Proof','',2)],
 'CASH_RECEIPT_IDENTIFIER_TYPE_CD': [('MOBILE_PHONE','휴대폰 번호','Mobile Phone','',1),('CASH_RECEIPT_CARD','현금영수증 카드','Cash Receipt Card','',2),('BUSINESS_REGISTRATION','사업자등록번호','Business Registration','',3)],
 'LOGIN_TYPE_CD / JOIN_LOGIN_TYPE_CD': [('EMAIL','이메일','Email','',1),('KAKAO','카카오','Kakao','',2),('NAVER','네이버','Naver','',3),('GOOGLE','구글','Google','',4),('APPLE','애플','Apple','',5)],
 'REFRESH_TOKEN_REVOCATION_REASON_CD': [('LOGOUT','로그아웃','Logout','',1),('LOGOUT_ALL','다른 기기 모두 로그아웃','Logout All','',2),('REUSE_DETECTED','재사용 감지','Reuse Detected','계열 전체 폐기',3),('PASSWORD_CHANGED','비밀번호 변경','Password Changed','',4),('WITHDRAWN','탈퇴','Withdrawn','',5),('ADMIN','관리자 강제','Admin','',6),('WITHDRAWAL_REQUESTED','탈퇴 신청','Withdrawal Requested','탈퇴 신청 때 신청한 기기를 뺀 다른 기기의 토큰 계열 폐기 (C-184 A)',7),('PASSWORD_RESET','비밀번호 재설정','Password Reset','재설정 링크나 본인인증으로 비밀번호를 재설정하면 그 회원의 모든 토큰 계열 폐기 (C-296 B)',8)],
 'VERIFICATION_PURPOSE_CD': [('JOIN','가입','Join','',1),('FIND_EMAIL','아이디 찾기','Find Email','',2),('RESET_PASSWORD','비밀번호 재설정','Reset Password','',3),('UNLOCK_LOGIN','로그인 잠금 해제','Unlock Login','',4),('RELEASE_DORMANT','휴면 해제','Release Dormant','',5),('RECOVER_SOCIAL','소셜 계정 복구','Recover Social','',6),('UNLOCK_PAYMENT_PIN','결제 비밀번호 잠금 해제','Unlock Payment PIN','',7),('GUEST_ORDER','비회원 주문 조회','Guest Order','선행 결정 14-3',8),('UPDATE_IDENTITY_INFO','본인 정보 변경','Update Identity Info','휴대폰 번호 변경·개명 재인증. 실명·휴대폰·통신사와 조합 해시를 갱신 (C-14) [확정 2026-11-23]',9),('LEGAL_GUARDIAN_CONSENT','법정대리인 동의','Legal Guardian Consent','미성년 회원의 법정대리인 본인인증 (C-87). 회원 ID는 미성년 회원',10),('GUEST_ORDER_CHECKOUT','비회원 주문 연령 확인','Guest Order Checkout Age Check','비회원 주문 전 본인인증. 만 19세 미만이면 회원 가입으로 안내 (C-85)',11),('GUEST_INQUIRY_RECOVERY','비회원 문의 잠금 복구','Guest Inquiry Recovery','다시 보기가 잠겼거나 문자를 다 쓴 신청인. 이름과 휴대폰이 신청인과 같을 때만 엶 (고객센터 CL-227 수정 A)',12),('PRIVACY_REQUEST','개인정보 요구 본인 확인','Privacy Request Identity Check','열람·정정·삭제·처리정지·동의 철회를 요구한 비회원과 대리인. 문의를 여는 것과 따로 확인한다 (고객센터 CL-222 A)',13)],
 'VERIFICATION_METHOD_CD': [('MOBILE_PHONE','휴대폰 본인확인','Mobile Phone','',1),('SIMPLE_AUTHENTICATION','간편인증','Simple Authentication','',2)],
 'DELIVERY_PLACE_CD': [('DOOR','문 앞','Front Door','',1),('SECURITY_OFFICE','경비실','Security Office','',2),('PARCEL_LOCKER','택배함','Parcel Locker','',3),('IN_PERSON','직접 수령','In Person','',4),('OTHER','기타','Other','배송 요청 사항 필수 (C-60)',5)],
 'SOCIAL_ACCOUNT_EVENT_TYPE_CD': [('LINK','연결','Link','소셜 계정을 회원에 연결 (가입 포함)',1),('UNLINK','연결 해제','Unlink','회원 요청, 탈퇴 확정, 제공자 쪽 해제 통보',2),('TOKEN_REVOKE','제공자 토큰 폐기','Provider Token Revoke','{MBR_LOGIN_ACCOUNT.PROVIDER_REFRESH_TOKEN_ENC}로 제공자 연결 폐기 (C-51)',3),('LOGIN','로그인','Login','실패만 기록',4),('TOKEN_REVOKE_CANCEL','제공자 토큰 폐기 취소','Provider Token Revoke Cancel','폐기 대기 중 같은 소셜 계정으로 재가입해 옛 행을 폐기 없이 지움. 회원 ID는 옛 회원 (C-69)',5)],
 'SOCIAL_ACCOUNT_EVENT_RESULT_CD': [('SUCCESS','성공','Success','',1),('FAILED','실패','Fail','',2)],
 'REQUEST_SOURCE_CD': [('PRODUCT_DETAIL','상품 상세','Product Detail','상품 상세의 품절 사이즈에서 신청',1),('CART','장바구니','Cart','장바구니의 품절 행에서 신청',2),('WISHLIST','위시리스트','Wishlist','찜 목록의 품절 상품에서 신청',3)],  # 재입고 알림 신청 경로 (주문 OC-51 B, 2026-12-20 반영)
 'WISHLIST_SOURCE_CD': [('PRODUCT_DETAIL','상품 상세','Product Detail','상품 상세에서 컬러를 골라 찜',1),('PRODUCT_LIST','상품 목록','Product List','카테고리·브랜드 목록의 상품 카드',2),('SEARCH_RESULT','검색 결과','Search Result','검색 결과의 상품 카드',3),('EXHIBITION','기획전','Exhibition','기획전 화면. 기획전 번호를 함께 남긴다',4),('RECOMMENDATION','추천 영역','Recommendation','개인화·연관 상품 추천 영역',5),('UNKNOWN','화면 미확인','Unknown','원래 화면을 모르는 비회원 찜 이관 건 (C-214 A)',6)],
 'DEVICE_SESSION_TYPE_CD': [('DEVICE','로그인 기기','Login Device','앱 설치 하나 또는 브라우저 하나 (9-1 B). 기기 정보·앱 푸시·생체 인증 값을 담는다 (C-205 A)',1),('REFRESH_TOKEN','리프레시 토큰','Refresh Token','최초 발급이나 순환 재발급으로 만든 토큰 하나. 부모 기기 행을 가리킨다 (7-1 B, 7-3 B, C-205 A)',2)],
 'EXTERNAL_IDENTITY_LOG_TYPE_CD': [('IDENTITY_VERIFICATION','본인인증','Identity Verification','휴대폰 본인확인·간편인증 업체 요청·결과 (C-193 B)',1),('SOCIAL_ACCOUNT_EVENT','소셜 로그인 이벤트','Social Login Event','소셜 연결·해제·제공자 토큰 폐기·폐기 취소·로그인 실패. 2차에 씀 (C-193 B)',2)],
 'VERIFICATION_RESULT_CD': [('REQUESTED','요청','Requested','',1),('SUCCESS','성공','Success','',2),('FAILED','실패','Fail','',3),('CANCELED','고객 취소','Canceled','',4)],
 'CHANGE_REASON_CD (등급 이력)': [('JOIN','가입 첫 등급','Join','',1),('BATCH','월 배치 승급','Batch','',2),('MANUAL','관리자 수동 지정','Manual','',3),('MANUAL_EXPIRED','수동 등급 만료 복귀','Manual Expired','',4),('MERGE','계정 병합','Merge','',5)],
 'RESTRICTION_TYPE_CD': [('ORDER','주문','Order','',1),('COUPON_POINT','쿠폰·적립금 사용','Coupon and Point','',2),('REVIEW','리뷰 작성','Review','',3),('PAYMENT','결제','Payment','',4),('INQUIRY','문의 작성','Inquiry','',5),('ACCOUNT_SUSPENSION','전체 정지','Account Suspension','모든 기능 정지. 기간·사유는 이 제재 행에 두고, 회원 상태 `SUSPENDED`로 반영',6)],
 'CONSENT_ITEM_CD': [('TERMS_OF_SERVICE','이용약관','Terms of Service','필수',1),('PRIVACY_NOTICE','개인정보 수집·이용 고지 확인','Personal Information Collection Notice Confirmation','고지 확인 (동의 아님). 계약 이행 근거라 철회 대상이 아니며 동의 여부는 항상 Y. 결정 때 코드는 `PRIVACY_COLLECTION` (법률 L9-1)',2),('PRIVACY_USAGE_NOTICE','개인정보 이용·제공 내역 통지','Personal Information Usage Notice','통지 설정 (동의 아님). 동의 여부 N = 통지 거부. 개인정보 보호법 20조의2 (법률 L9 후속)',3)] + [(p, ko, en, '선택', i+4) for i, (p, ko, en) in enumerate(CONSENT)],
 'CONSENT_PATH_CD': [('JOIN','가입','Join','',1),('MY_PAGE','마이페이지','My Page','',2),('EVENT','이벤트','Event','',3),('RECONFIRMATION','2년 재확인','Reconfirmation','',4),('REGISTRATION','계좌·결제수단 등록','Registration','',5),('ADMIN_PROXY','관리자 대리','Admin Proxy','',6),('WITHDRAWAL','탈퇴 처리','Withdrawal','',7),('MERGE','계정 병합','Account Merge','병합 화면에서 다시 받은 선택 동의, 또는 관리자 처리에서 철회 우선 규칙으로 바뀐 항목 (C-178 C)',8),('UNSUBSCRIBE_LINK','수신거부 링크','Unsubscribe Link','광고 메시지 끝의 수신거부·동의 철회 링크로 로그인 없이 처리한 철회. 행위자는 회원 본인 (C-268 A, 알림 NT-37 A)',9)],
 'PREFERENCE_DIMENSION_CD': [('CATEGORY','카테고리','Category','`CATEGORY_ID` 사용',1),('STYLE_MOOD','스타일 무드','Style Mood','',2),('FIT','핏','Fit','상의·하의 구분은 코드값으로',3),('PRICE_RANGE','가격대','Price Range','',4)],
 'PREFERENCE_SOURCE_CD': [('EXPLICIT','고객 선택','Explicit','고정 점수 80',1),('INFERRED','행동 추론','Inferred','',2)],
 'INSPECTION_STATUS_CD': [('PENDING','검수 대기','Pending','',1),('APPROVED','승인','Approved','',2),('REJECTED','반려','Rejected','',3)],
 'LEGAL_GUARDIAN_RELATION_CD': [('FATHER','부','Father','',1),('MOTHER','모','Mother','',2),('GUARDIAN','후견인','Guardian','',3)],
 'CONSENT_END_REASON_CD': [('REVOKED','법정대리인 철회','Revoked by Guardian','',1),('ADULTHOOD','성년 도달','Reached Adulthood','만 19세가 된 날 일 배치가 채움',2),('WITHDRAWN','회원 탈퇴','Member Withdrawn','',3),('REPLACED','새 동의로 대체','Replaced by New Consent','법정대리인이 바뀌어 다시 동의',4)],
 'WITHDRAWAL_TYPE_CD': [('SELF','본인 신청','Self-Requested','회원 측이 시작한 탈퇴. 앱·웹 신청, 고객센터 대리 접수(상담원은 상태 이력), 대리인 요청(개인정보 보호법 38조, 증빙은 상담 기록) 모두 (C-151 A). 7일 유예 뒤 확정, 유예 중 철회 가능 (39-3)',1),('ADMIN','운영자 직권','Administrative','약관 중대 위반·부정 이용·명의도용 확인으로 이용 계약 해지. 유예 없이 바로 확정 (C-131 A, C-150 A). 2차에 씀 (C-142 A)',2),('DECEASED','사망','Deceased','유족이 사망 사실을 알려 와 고객센터가 확인한 뒤 정리. 유예 없이 바로 확정, 처리 관리자 필수, 사유 NULL. 증빙(가족관계증명서 등)은 고객센터 상담 기록. 2차에 씀 (C-149 A)',3)],
 'ANALYTICS_DATA_DELETION_STATUS_CD': [('NOT_TRANSFERRED','외부 전송 없음','Not Transferred','국외 이전 동의가 한 번도 없어 외부로 보낸 적 없음. 식별값 바로 NULL',1),('PENDING','요청 대기','Pending','탈퇴 확정 직후 또는 재시도 대기',2),('REQUESTED','요청함','Requested','삭제 API 호출 성공, 완료 확인 전',3),('CONFIRMED','완료','Confirmed','업체 쪽 삭제 완료 확인. 식별값 NULL',4),('FAILED','최종 실패','Failed','시도 한도 초과. 운영자 수동 처리를 마치면 `CONFIRMED`로 바꿈 (C-141 A). 이 상태로 남은 행이 미처리 목록',5)],
 'ENTRANCE_ACCESS_METHOD_CD': [('PASSWORD','공동현관 비밀번호','Entrance Password','암호문 필수 입력',1),('CALL_SECURITY','경비실 호출','Call Security Office','',2),('FREE_ACCESS','자유 출입','Free Access','',3),('OTHER','기타','Other','암호문에 방법 입력',4)],  # C-114 A: 주문 OC-100 A와 같은 값
 'CREATED_BY_TYPE_CD / UPDATED_BY_TYPE_CD / DELETED_BY_TYPE_CD / RELEASED_BY_TYPE_CD': [('MEMBER','회원','Member','회원 본인 작업. 식별자는 회원 ID (선행 결정 8, C-227 A)',1),('ADMIN','관리자','Administrator','관리자 작업. 대리 작업도 실제 작업한 관리자 ID',2),('SYSTEM','시스템','System','애플리케이션 자동 처리',3),('BATCH','배치','Batch','배치 작업. DB 배치(MySQL Event Scheduler)는 저장 프로시저에서 직접 채운다 (MY-12 A)',4),('EXTERNAL','외부 연동','External','외부 업체 연동. 식별자는 업체 코드',5),('GUEST','비회원','Guest','비회원 작업. 식별자는 비회원 주문번호',6)],
 'SAVED_PAYMENT_METHOD_STATUS_CD': [('ACTIVE','사용 중','Active','',1),('DELETION_PENDING','삭제 대기','Deletion Pending','PG API 재시도 중',2)],
 'LAST_PAYMENT_METHOD_CD / PAYMENT_METHOD_CD': [('CARD','카드','Card','결제 `PAY_PAYMENT.PAYMENT_METHOD_CD` 값 목록 재사용 (C-220 A)',1),('ONE_CLICK','원클릭 (저장 카드)','One-Click Saved Card','',2),('EASY_PAY','간편결제','Easy Pay','',3),('VIRTUAL_ACCOUNT','가상계좌','Virtual Account','',4),('ACCOUNT_TRANSFER','계좌이체','Account Transfer','',5),('MOBILE_PHONE','휴대폰 결제','Mobile Phone Payment','',6),('GIFT_CERTIFICATE','외부 상품권','External Gift Certificate','2차. 저장 결제수단에는 쓰지 않는다(애플리케이션이 막음). 결제 PYC-216 A, 회원 45-2',7)],
}

# 2차 확정 2개 (C-312 A~C-315 A)는 phase2.py가 위 정의를 고쳐 만든다 (2026-12-25)
import os as _os
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'phase2.py'), encoding='utf-8').read(), 'phase2.py', 'exec'))
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'phase3.py'), encoding='utf-8').read(), 'phase3.py', 'exec'))  # 3차에서 먼저 여는 2개 (C-402 A)
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'setting.py'), encoding='utf-8').read(), 'setting.py', 'exec'))  # 회원 개인 설정 38칸 (C-326 A)
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'preference.py'), encoding='utf-8').read(), 'preference.py', 'exec'))  # 취향 점수 (C-404 B)
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'tag.py'), encoding='utf-8').read(), 'tag.py', 'exec'))  # 회원 태그 (C-401 A)
exec(compile(open(_os.path.join(_os.path.dirname(_os.path.abspath(__file__)), 'employee_end.py'), encoding='utf-8').read(), 'employee_end.py', 'exec'))  # 임직원 자격 종료 (C-351 A)

CONFIRM = [
 ('이메일 변경 인증 대기값 (시스템 도메인) [닫힘]', '이메일 변경 시 새 주소는 인증이 끝날 때까지 `SYS_VERIFICATION_CODE`에 보관하고, 인증 후 회원 테이블 이메일을 교체한다 (2026-11-22 결정 B). 2026-12-07 C-274 A로 닫았다: 시스템이 인증 대기값 암호문 `PENDING_VALUE_ENC`를 두었다 (시스템 SY-16 A).', '`SYS_VERIFICATION_CODE` (시스템 도메인)'),
 ('회원 ↔ 배송지 순환 FK (C-47) [닫힘]', '2026-12-05 C-255 A로 닫았다: DDL 생성기(IM-4 A)는 도메인 파일에서 테이블을 모두 만든 뒤 FK를 `ALTER TABLE`로 걸고, 기본 배송지 FK는 C-188 B로 회원 상세 `MBR_MEMBER_DETAIL`에 있으며 부모 배송지가 2차라 1차 DDL에서는 `V10__cross_fk.sql`의 1차 밖 부모 FK 주석 목록에 있고 배송지 테이블을 만드는 2차 Flyway 파일에서 건다. '
  '처음 기록: 회원 행을 먼저 만들고(기본 배송지 NULL) 배송지를 등록한 뒤 기본 배송지를 채운다. 배송지를 지울 때는 회원 쪽 값을 먼저 바꾼다 (복합 FK라 ON DELETE SET NULL을 쓸 수 없음). DDL 순서 (C-56): ① 회원을 이 FK 없이 생성 ② `MBR_DELIVERY_ADDRESS` 생성(UK 포함) ③ `ALTER TABLE … ADD CONSTRAINT`.', '`MBR_MEMBER_DETAIL.DEFAULT_DELIVERY_ADDRESS_ID`'),
 ('회원 ↔ 저장 결제수단 순환 FK (C-67, C-168 C로 해소) [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 최근 저장 결제수단 ID가 회원 설정 테이블로 옮겨져 순환이 없어졌고(C-168 C), 회원 ↔ 배송지 순환은 C-255 A로 닫혔다.', '`MBR_MEMBER_SETTING.LAST_SAVED_PAYMENT_METHOD_ID`'),
 ('탈퇴 시 처리 미결정 테이블 [닫힘]', '2026-12-05 C-241~C-245로 모두 정했다: 프로필 이미지·선호 정보는 탈퇴 확정 즉시 삭제(C-241 A, C-242 A), 임직원 할인 한도는 남김(C-243 A), 광고 제공 이력은 삭제 요청 대상으로 표시(C-244 A), 제재는 메모 2개만 NULL(C-245 A). 처음 기록: 28-4 목록(즉시 물리 삭제)은 프로필 이미지·선호 정보·임직원 할인 한도·광고 제공 이력·제재·병합 이력이 정해지기 전이었다. 등급 이력은 C-167 B로 정했다 (탈퇴 확정 즉시 삭제).', '`MBR_PROFILE_IMAGE`, `MBR_PREFERENCE` 외 4개'),
 ('보유 기간 미결정 테이블 [닫힘]', '2026-12-05 정했다: 제재 종료 + 3년(C-245 A), 광고 제공 이력 삭제 확인 + 5년(C-244 A), 임직원 할인 한도 할인 연도 말일 + 10년(C-243 A). 처음 기록: 제재, 광고 제공 이력, 임직원 할인 한도의 보유 기간은 결정 항목이 없었다. 등급 이력은 C-167 B로 3년, 병합 이력은 C-181 B로 10년.', '해당 테이블'),
 ('결정에 없던 제안 컬럼 [닫힘]', '2026-12-05 C-247 A로 3개 모두 두고 [제안] 표시를 지웠다. 처음 기록: 정의서를 만들며 필요해 보여 추가한 컬럼. 각 컬럼 설명에 [제안: 결정 항목 아님] 표시.', '`PURCHASE_STATISTICS_CALCULATED_AT`, `WISHLISTED_SALE_PRICE_AMT`, `VIEW_CNT` (`WITHDRAWAL_REASON_CD`는 2026-11-30 C-131~C-133으로 정해 뺐다)'),
 ('결정 때와 이름을 바꾼 컬럼 [닫힘]', '2026-12-05 C-248 A로 바꾼 이름 그대로 둔다. `PERSONALIZATION_YN` → `PERSONALIZATION_REJECTED_YN` (뜻 명확화), `TARGET_ID` → `CATEGORY_ID` (FK 이름 규칙), `REJOIN_BLOCK_UNTIL` → `REJOIN_BENEFIT_RESTRICTION_END_DT` (분류어 규칙, 39-1 C 반영).', '`MBR_MEMBER`, `MBR_PREFERENCE`'),
 ('다른 도메인 FK 이름 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 부모 PK 이름이 모두 정해졌다: `SYS_ADMIN_USER.ADMIN_USER_ID`(관리자 AD-1 A, C-273 A), `PRD_STYLE_COLOR`·`PRD_CATEGORY`(상품), `PRM_DISCOUNT_POLICY`(프로모션), `SYS_EXTERNAL_VENDOR`(시스템 SY-20 A). 테이블 이름 자체는 테이블 이름 확정 때.', '여러 테이블'),
 ('암호문 길이 [닫힘]', '2026-12-05 C-254 A로 지금 평문 최대값(이메일 254, 상세 주소 200, 배송 요청 300, 휴대폰 20, 환불 계좌 30, 빌링키 200, 소셜 리프레시 토큰 512바이트 등)으로 `_ENC` 길이(평문 + 29)를 확정했다. 화면 입력 최대 길이를 같은 값으로 막고 넘으면 저장 전 거부, 외부 값이 길어지면 `VARBINARY` 길이를 늘리는 마이그레이션. 처음 기록: 평문 최대값은 가정이었다.', '`_ENC` 컬럼 전체'),
 ('평문 컬럼 길이 [닫힘]', '2026-12-13 닫음 (확인 목록 정리, 회원 C-292 경위): 이름 50자, 주소 100자, SNS 주소 500자로 확정, 화면 입력 제한도 같게. 외부 값이 넘으면 길이를 늘리는 마이그레이션 (C-292 A).', '이름·주소·SNS 주소 컬럼'),
 ('데이터 변경 대상 회원 항목 [1차 닫힘]', '회원 26-1 지정 항목 중 시스템 `DATA_CHANGE_TARGET`에 없는 것: 1차 8개(`BIRTH_DT`, `GENDER_CD`, `FOREIGNER_YN`, `PASSWORD_HASH` 변경 사실만, `MEMBER_TYPE_CD`, `MANUAL_GRADE_YN`, `MANUAL_GRADE_END_DT`, `MANUAL_GRADE_REASON_CN` 이전·이후 값)는 시스템 `DATA_CHANGE_TARGET` `DCT_0013`~`DCT_0020`으로 더함(늦은 블록 102801~102808, 2026-12-06, C-257 재확인 A). 2차 13개(환불 계좌 3, 체형 2, 알림 설정 6, 임직원 여부 1, 예금주 이름은 변경 사실만 [제안])는 회원 2차 컬럼 검토 때 (C-257 B).', '시스템 `sys/data.py` `DATA_CHANGE_TARGET`'),
 ('고빈도 시퀀스 (CACHE 100) [닫힘]', '리프레시 토큰, 본인인증 로그, 등급 이력, 동의 이력, 선호 정보를 고빈도로 제안했었다. 2026-12-03 DB 전환 MY-1 A로 PK가 `AUTO_INCREMENT`가 되어 시퀀스와 CACHE가 없어졌다.', '해당 테이블'),
]
