# WMS DDL 대응 파일 (구현 결정 IM-10 A, IM-11 A). ddl/gen.py --stub이 키를 더하고, 값은 손으로 적는다.
# 값: [('CK', 이름, 식) | ('UK'|'IX', 이름, '컬럼, 컬럼' 또는 '(식)') | ('FK', 이름, '컬럼', 부모 테이블, '부모 컬럼')
#      | ('APP'|'BATCH'|'NOTE', 설명) | ('AUTO', 설명)] 의 목록. None = 아직 안 옮김. APP 앱 검사, BATCH 매일 검증, NOTE 설명, AUTO 다른 칸에서 만듦.
# 키 해시는 정의서 문장 sha1 앞 10자라, 문장이 바뀌면 새 키가 생기고 옛 키는 --stub 출력에 "사라진 키"로 나온다.
ROWS = {
    # 창고 역할이 보관 센터이면 CUSTOMER_SHIPMENT_YN = 'N' (재고 IC-351 B)
    ('SCM_WAREHOUSE', 'ck', '275390954c'): None,
    # CUSTOMER_SHIPMENT_YN = 'Y'이면 CARRIER_CUSTOMER_CD IS NOT NULL (WC-5 A). 고객 출고가 N이면 NULL이어도 된다 (창고 이동 박스를 택배로 보내면 채움)
    ('SCM_WAREHOUSE', 'ck', 'ced6513635'): None,
    # UK UK_SCM_WAREHOUSE_WAREHOUSE_CD (WAREHOUSE_CD) (재사용 금지, WC-1 A)
    ('SCM_WAREHOUSE', 'ix', 'd5fd3e94ac'): None,
    # UK 함수 인덱스: UK_SCM_WAREHOUSE_ACTIVE_FULFILLMENT ((CASE WHEN WAREHOUSE_ROLE_CD = 'FULFILLMENT' AND USE_YN = 'Y' AND DELETE
    # D_AT IS NULL THEN 1 END)) (사용 중인 출고 센터 1곳, 재고 IC-351 B, IC-368 A, MY-8 A)
    ('SCM_WAREHOUSE', 'ix', '7e9117cc29'): None,
    # IX IX_SCM_WAREHOUSE_RESPONSIBLE_ADMIN_ID (RESPONSIBLE_ADMIN_ID, FK)
    ('SCM_WAREHOUSE', 'ix', 'ab4c88fa76'): None,
    # USE_YN = 'N'이면 LOCATION_STOP_REASON_CD IS NOT NULL, USE_YN = 'Y'이면 중지 사유 코드와 상세 사유 모두 NULL (WC-10 A)
    ('SCM_LOCATION', 'ck', '7bbd9993f6'): None,
    # LOCATION_STOP_REASON_CD = 'OTHER'이면 LOCATION_STOP_REASON_CN IS NOT NULL (WC-10 A)
    ('SCM_LOCATION', 'ck', 'eb7e30bb9e'): None,
    # UK UK_SCM_LOCATION_WAREHOUSE_ID_LOCATION_CD (WAREHOUSE_ID, LOCATION_CD) (창고 FK 인덱스를 겸함, 재고 IC-354 A, WC-7 A)
    ('SCM_LOCATION', 'ix', '7f5af40184'): None,
    # 여러 행 조건 (애플리케이션 검사 + 매일 검증 배치): 현재고 대표 로케이션은 그 현재고와 같은 창고의, 보관·피킹 용도의, 사용 중이고 지우지 않은 로케이션 (재고 IC-354 A). 대표 로케이션으로 쓰이는 로
    # 케이션은 사용 중지하지 않는다 (WC-10 A)
    ('SCM_LOCATION', 'ix', '38d53ea071'): None,
}
COL = {
    # 업무에서 부르는 창고 코드. 영문 대문자 3자 + 숫자 2자 (CK REGEXP_LIKE(WAREHOUSE_CD, '^[A-Z]{3}[0-9]{2}$')). 로케이션 라벨의 앞부분이 된다. 재사용하지 않고, 지우기 
    # 전 SYS_RESERVED_KEY(유형 WAREHOUSE_CD, 시스템 SY-14 A)로 옮긴다 (WC-1 A, 선행 4). 예: ICH01 이천, BSN01 부산.
    ('SCM_WAREHOUSE', 'WAREHOUSE_CD', 'CK (형식)'): None,
    # 송장에 찍는 보내는 사람 전화번호. 숫자와 하이픈만 (REGEXP_LIKE(REPRESENTATIVE_PHONE_NUMBER_VAL, '^[0-9-]{8,20}$'), WC-2 A). 담당자 개인 휴대폰은 넣지 않는
    # 다.
    ('SCM_WAREHOUSE', 'REPRESENTATIVE_PHONE_NUMBER_VAL', 'CK (형식)'): None,
    # 영문 대문자·숫자 1~5자 (REGEXP_LIKE(ZONE_CD, '^[A-Z0-9]{1,5}$')). 2차 실사 구역 배정에 쓴다 (WC-7 A). 예: A, R.
    ('SCM_LOCATION', 'ZONE_CD', 'CK (형식)'): None,
    # 구역과 같은 형식 (WC-7 A). 예: 01.
    ('SCM_LOCATION', 'AISLE_CD', 'CK (형식)'): None,
    # 구역과 같은 형식 (WC-7 A). 예: 03.
    ('SCM_LOCATION', 'LEVEL_CD', 'CK (형식)'): None,
    # 칸으로 나눈 선반만. NULL 허용, 값이 있으면 구역과 같은 형식 (WC-7 A). 예: 소형 잡화 선반 1.
    ('SCM_LOCATION', 'BIN_CD', 'CK (형식)'): None,
}
GEN = {
}
TABLE = {}
