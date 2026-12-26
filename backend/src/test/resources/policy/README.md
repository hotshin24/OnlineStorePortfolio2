# 정책 키 시험 자료 복구

`policy_keys_next.tsv`는 누락된 공통 시험 자원을 Git 이력에서 복구한 것이다.
- 기본 목록: `3bbf2abcd:tools/pdfgen/util/policy_keys_next.tsv` (85줄).
- 분실 환불 정책 4행: `b1c460bd0`의 같은 파일. 현재 V334의 키와 일치한다.
- 정책 구분과 사유를 새로 정하지 않았으며 빈 자원이나 자동 누락 허용을 쓰지 않는다.
- 원본 tools 경로가 돌아오면 이 복구본을 원본에 대조한 뒤 단일 출처로 합쳐야 한다.
- 기존 later 목록의 STOCK_POLICY.RESTOCK_NOTIFY_MIN_QTY는 현재 PolicyKey에서 이미 읽는다.
  기대값은 유지했으므로 이 중복은 PolicyKeyCoverageTest가 계속 검출한다.
