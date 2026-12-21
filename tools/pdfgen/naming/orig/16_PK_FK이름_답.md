B안으로 확정한다.

- PK 컬럼 변경 3개 및 복합 PK 유지
- 연계 참조 컬럼 변경 5개
- ORD_ORDER_RECORD.IDENTITY_VERIFICATION_LOG_ID는 EXTERNAL_IDENTITY_LOG_ID로 변경
- 제약·인덱스 전용 약어 STYLE_DISPLAY_CONTENT_HIST_ID → SDCH_ID 추가
- 제약·인덱스 전용 약어 DISPLAY_CONTENT_TYPE_CD → DCT 변경

확정 내용을 NS-31로 명명규칙 결정 기록에 추가하고 관련 정책 문서에 반영해 줘. NS-30의 기존 약어로 해결 가능하다는 설명도 실제 검증 결과에 맞게 정정한다.

복합 PK 구성과 순서, 기존 참조 관계, 데이터 타입, 제약조건 및 파티션 정책은 유지한다.

실제 테이블명·컬럼명·DDL·DB·설계 정의서·ERD·백엔드·프론트엔드는 수정하지 않는다. 커밋·푸시도 하지 않는다.
