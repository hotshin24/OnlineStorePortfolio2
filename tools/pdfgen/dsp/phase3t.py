# 노출 대상 (C-401 A의 변경 영향, 사용자 승인 2026-12-25 11:33). 회원 태그와 함께 연다. phase3d.py 끝에서 실행한다 (9번)
TG = 'PRM_DISPLAY_TARGET'
_put3(TG, '기획전이나 메인의 배너를 누구에게 보일지 (PM-77 A, C-401 A). 대상이 없으면 모두에게 보인다. **빼는 줄이 이긴다:** 하나라도 맞으면 보이지 않는다. 넣는 줄이 있으면 그 가운데 하나에 맞아야 보인다. 주소로 바로 들어와도 같은 판단을 하고 "대상 회원 전용"이라고 알린다. '
 '가격과 할인은 여기서 다르게 하지 않는다. 승인받은 판이나 기획전의 대상은 고치지 못한다. 예: 아우터 관심 태그의 회원에게만, 임직원은 빼고.',
 'PM-77 A, C-401 A (사용자 승인 2026-12-25 11:33)', '물리 삭제. 부모를 지울 때 먼저', '부모와 같이',
 [('부모', [_o('DISPLAY_TARGET_ID', TG), _o('EXHIBITION_ID', TG, cons='FK → `PRM_EXHIBITION`'), _o('DISPLAY_SECTION_ID', TG, cons='FK → `PRM_DISPLAY_SECTION`'), _o('DISPLAY_SECTION_ITEM_ID', TG, cons='FK → `PRM_DISPLAY_SECTION_ITEM`'), _o('DISPLAY_CONTENT_ID', TG, cons='FK → `PRM_DISPLAY_CONTENT`'), _o('TARGET_PARENT_KEY_VAL', TG)]),
  ('대상', [_cd3('INCLUSION_TYPE_CD', '포함 구분 코드', 'Inclusion Type Code', '넣기, 빼기. 빼기가 이긴다.', n=10), _o('AUDIENCE_TYPE_CD', TG, cons='CK (값 목록)', desc='회원 등급, 비회원, 회원 전체, 신규 회원, 임직원, 회원 태그.'), _o('GRADE_ID', TG, cons='FK → `MBR_GRADE`', desc='등급일 때만 (CK). 등급 기준이 새 버전으로 바뀌면 같은 등급의 새 버전 줄이 있는지 매일 검증이 본다.'),
    fk('TAG_ID', '회원 태그 식별 번호', 'Member Tag Identifier', 'MBR_TAG', 'Y', desc='태그일 때만 (CK). 응대 태그는 고를 수 없다 (앱 검사). 손으로 붙인 태그라도 개인화를 켜지 않은 회원은 맞지 않은 것으로 본다 (C-408 A 조건). 사용을 멈춘 태그와 떼거나 기한이 지난 태그는 맞지 않은 것으로 본다.'), ('NEW_MEMBER_DAY_CNT', '신규 회원 기준 일수', 'New Member Day Count', 'INT', 'Y', '', 'CK (>= 1)', '이 행사만 기준을 다르게 할 때. 신규 회원일 때만 (CK). NULL이면 정책값 `DISPLAY_POLICY.NEW_MEMBER_DAYS`를 그때그때 읽는다.'),
    _o('AUDIENCE_KEY_VAL', TG, desc="`CONCAT(AUDIENCE_TYPE_CD, ':', COALESCE(GRADE_ID, TAG_ID, NEW_MEMBER_DAY_CNT, 0))`. 같은 대상을 넣으면서 빼지 못하게 UK (부모 키, 대상 키).")]),
  ('적용', [_ts3('APPLY_START_AT', '대상 적용 시작 일시', 'Apply Start At', '예: 등급 회원이 하루 먼저 보고, 다음 날부터 모두. NULL이면 바로.'), _ts3('APPLY_END_AT', '대상 적용 종료 일시', 'Apply End At', '이 시각부터 이 줄을 보지 않는다. NULL이면 계속.'),
    _vc3('TARGET_REASON_CN', '대상 지정 사유', 'Target Reason Content', 167, '빼는 줄이면 필수 (CK). "왜 저는 안 보이나요?"에 답한다.'), _adm3('REGISTERED_BY_ADMIN_USER_ID', '등록 관리자 식별 번호', 'Registered By Administrator Identifier')])],
 [('PARENT', '부모 네 칸 가운데 정확히 하나 (선행 6)', '(EXHIBITION_ID IS NOT NULL) + (DISPLAY_SECTION_ID IS NOT NULL) + (DISPLAY_SECTION_ITEM_ID IS NOT NULL) + (DISPLAY_CONTENT_ID IS NOT NULL) = 1'),
  ('AUDIENCE', '대상 종류에 맞는 칸만 있음', "(AUDIENCE_TYPE_CD = 'MEMBER_GRADE') = (GRADE_ID IS NOT NULL) AND (AUDIENCE_TYPE_CD = 'MEMBER_TAG') = (TAG_ID IS NOT NULL) AND (NEW_MEMBER_DAY_CNT IS NULL OR AUDIENCE_TYPE_CD = 'NEW_MEMBER')"),
  ('APPLY_PERIOD', '적용 종료는 시작보다 뒤', 'APPLY_START_AT IS NULL OR APPLY_END_AT IS NULL OR APPLY_END_AT > APPLY_START_AT'), ('EXCLUDE_REASON', '빼는 줄이면 사유 필수', "INCLUSION_TYPE_CD <> 'EXCLUDE' OR TARGET_REASON_CN IS NOT NULL")],
 [('UK', 'PARENT_AUDIENCE', 'TARGET_PARENT_KEY_VAL, AUDIENCE_KEY_VAL', '(한 부모에 같은 대상은 한 번)')] + [('IX', x, x, '(FK)') for x in ('EXHIBITION_ID', 'DISPLAY_SECTION_ID', 'DISPLAY_SECTION_ITEM_ID', 'DISPLAY_CONTENT_ID', 'GRADE_ID', 'TAG_ID', 'REGISTERED_BY_ADMIN_USER_ID')])
CODES['AUDIENCE_TYPE_CD'] = CODES['AUDIENCE_TYPE_CD'] + [('MEMBER_TAG', '회원 태그', 'Member Tag', '태그 필수. 응대 태그는 안 됨 (C-401 A)') + ((len(CODES['AUDIENCE_TYPE_CD']) + 1) * (10 if CODES['AUDIENCE_TYPE_CD'][0][4] == 10 else 1),)]
