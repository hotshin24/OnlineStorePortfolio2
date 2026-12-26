# C36-025 격리 자료 준비
상태: 부분 구현. 27개 시험 준비 완료가 아니다. 정본은 frontend/e2e/scripts/security-data/이며 이 폴더는 인계 사본이다.

## 실행 조건
검수 DB와 분리된 DB·파일 저장소, 동일 서버 커밋, 데모 본인인증·PG, 외부 문자·결제·메일 차단이 필요하다.
서버·배치·작업자를 정지한 상태에서 DB·파일 저장소의 일관된 복원점 둘을 확보한다.
앱 DB 권한은 유지한다. 확인 환경 변수는 실제 격리의 증명이 아니므로 담당자가 독립 확인한다.
로컬 8401로 연결한 격리 환경에서만 실행한다. 접속·자격은 환경 변수로 공급하며 로그인 파일·.env를 읽지 않는다.

## API 생성
필수 환경 변수: PREP_BASE_URL(http://127.0.0.1:8401), PREP_ISOLATED_DB(YES), PREP_EXTERNAL_BLOCKED(YES),
PREP_DB_RESTORE_POINT, PREP_FILES_RESTORE_POINT, PREP_SERVER_COMMIT, PREP_MEMBER_PASSWORD,
PREP_SKU_ID(구매 가능·재고 4개 이상), PREP_INQUIRY_TYPE(options에서 확인한 주문 관련 문의 코드).
복원점 이름에 접속 문자열·비밀을 넣지 않는다.
`python3 prepare.py /비공개경로/manifest.json`
고객 둘 → 각 고객의 카드 승인 주문 → 별도 카드 승인 주문 취소 요청 → 사진 첨부 문의 순서다.
응답의 번호를 한 JSON에 단계마다 저장한다. 취소 요청 수락을 환불 완료로 세지 않는다.
출력 파일은 배타 생성·0600이며 비밀번호·토큰·쿠키를 저장하지 않는다. 이메일·번호도 비공개로 전달한다.
실패 중 번호 누락 가능성이 있으므로 전체 복원점을 사용한다. 부분 준비 종료값 2, 실패 1이며 성공 0은 아직 없다.

관리자 선택 입력은 PREP_ADMIN_COOKIE(정식 로그인·MFA 세션), PREP_ADMIN_CREATE_BODIES(요청 배열 JSON)다.
계정 options에서 확인한 역할별로 loginId, employeeNo, adminNm, mobilePhone, email, roles, scopes, reasonCd, reasonCn을 공급한다.
roles 원소: adminRoleId, validFromAt, validToAt. scopes 원소: scopeTypeCd, allTargetYn, warehouseId, brandId, validFromAt, validToAt.
담당 창고·브랜드를 다르게 하고 allTargetYn=N을 쓴다. 서버가 유효성을 검사한다.
생성된 계정·역할 부여·범위 부여 번호만 저장한다. 역할 완전성·담당 분리의 자동 검증은 미구현이다.
초기 비밀번호 전달·변경·MFA는 정식 절차가 별도로 필요하다. 생성만으로 로그인 가능한 계정으로 세지 않는다.

## 원장 fixture
`python3 ledger_fixture.py manifest.json > /비공개경로/ledger.sql`
PREP_REQUEST_ADMIN_ID, PREP_APPROVE_ADMIN_ID는 존재하는 서로 다른 관리자 숫자 ID다.
고객 둘이 DB에 각 한 행이고 관리자 둘이 존재하는지 먼저 확인한 뒤 격리 fixture 담당자가 해당 DB에서만 SQL을 실행한다.
도구는 DB에 접속하지 않는다. 고객마다 예치금·적립금 10000인 합성 자료로, 정식 지급 API의 검증 증거가 아니다.
FK·CHECK를 끄지 않는다. 같은 runId 재실행은 중복 키 실패하며 mysql --force를 쓰지 않는다.
SQL 오류 시 연결을 닫아 미커밋 트랜잭션을 롤백한다. 성공 마지막 JSON의 points/deposits가 각 2개인지 확인한다.
현재판 DB 추가 제약·잔액 API 반영은 미실행이며 원장 번호를 주 manifest로 자동 병합하는 단계는 미구현이다.

## 관측·복원
observe.sql 조회명: obs_action_counts, obs_access_counts, obs_point_totals, obs_deposit_totals, obs_refund_states.
준비 전/후·시험 후·복원 후 같은 읽기 계정으로 실행한다. 격리 DB 전체 집계이므로 다른 작업을 병행하지 않는다.
signed_total은 사용 가능 잔액과 다르다. 집계는 특정 대상 환불 완료의 증명이 아니며 번호별 COMPLETED 대응을 확인해야 한다.
전체 복원: 서버·배치·작업자 정지 → 준비 전 DB·파일 저장소 복원점을 함께 복원 → 격리 세션·캐시·대기열도 준비 전 상태 복원
→ 서버 재시작 → 관측 기준값과 대조 → 계정·주문·문의·파일의 준비 전 상태를 독립 확인한다.
폴더 삭제·감사 로그 DELETE·앱 권한 확대 명령은 제공하지 않는다. 주문 취소·문의 철회는 전체 복원이 아니다.

## 남은 연결과 근거
비회원 문자 인증 자료, 역할별 로그인 활성화, 원장 번호 자동 병합, 환불 완료 대상별 관측, C39 계약 연결, 실제 복원은 미완료다.
준비 공백은 자료/환경 분류이며 제품 결함이나 보안 합격으로 판정하지 않는다.
로컬 검증: `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -v test_prepare.py` 7개. 가짜 API는 실서버 증거가 아니다.
HTTP·DB·Docker·브라우저·전체 빌드·유료 AI 호출 없음. 실서버 실행 번호 없음.
계약 근거: frontend/e2e/lib/member.ts, AdminAccountController.CreateBody, MemberInquiryController.open,
InquiryQueryService.messages, V69__pay_ledger.sql, V4__sys_system.sql.
