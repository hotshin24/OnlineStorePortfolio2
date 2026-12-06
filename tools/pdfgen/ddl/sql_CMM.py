# CMM DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.
# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')
#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.
# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.
ROWS = {
    # ATTRn_TYPE_CD = 'CODE'이면 ATTRn_REF_GROUP_CD IS NOT NULL, 그 밖에는 ATTRn_REF_GROUP_CD IS NULL (n = 1~5, 5개 CHECK, CM-8 A). 형
    # 식이 NULL이면 참조 그룹도 NULL이어야 한다
    ('SYS_CODE_GROUP', 'ck', '5ea2f4acd8'): None,
    # UK UK_SYS_CODE_GROUP_CODE_GROUP_CD (CODE_GROUP_CD) (재사용 금지, 선행 4)
    ('SYS_CODE_GROUP', 'ix', '2b40f7f798'): None,
    # UK UK_SYS_CODE_GROUP_CODE_GROUP_ID_CODE_GROUP_CD (CODE_GROUP_ID, CODE_GROUP_CD) (값 테이블 복합 FK의 대상, CM-2 B)
    ('SYS_CODE_GROUP', 'ix', 'ab5254abec'): None,
    # UK UK_SYS_CODE_CODE_GROUP_CD_CODE_CD (CODE_GROUP_CD, CODE_CD) (CM-2 B)
    ('SYS_CODE', 'ix', '3f67ad4c44'): None,
    # IX IX_SYS_CODE_CODE_GROUP_ID_CODE_GROUP_CD (CODE_GROUP_ID, CODE_GROUP_CD) (복합 FK)
    ('SYS_CODE', 'ix', 'b96546ca3c'): None,
    # IX IX_SYS_CODE_CODE_GROUP_CD_SORT_SN (CODE_GROUP_CD, SORT_SN) (그룹별 표시 순서, CM-5 B)
    ('SYS_CODE', 'ix', '03cf839a55'): None,
    # 복합 FK FK_SYS_CODE_CODE_GROUP_ID (CODE_GROUP_ID, CODE_GROUP_CD) → SYS_CODE_GROUP UK (CODE_GROUP_ID, CODE_GROUP_CD) (CM-2 
    # B)
    ('SYS_CODE', 'ix', '7f8b100fdd'): None,
    # UK UK_SYS_CODE_GROUP_COLUMN_TABLE_NM_COLUMN_NM (TABLE_NM, COLUMN_NM) (컬럼마다 그룹 하나, CM-13 A)
    ('SYS_CODE_GROUP_COLUMN', 'ix', 'b6ff7e009a'): None,
    # IX IX_SYS_CODE_GROUP_COLUMN_CODE_GROUP_ID (CODE_GROUP_ID, FK)
    ('SYS_CODE_GROUP_COLUMN', 'ix', 'f22a227953'): None,
}
COL = {
}
GEN = {
}
TABLE = {}
