# 매출 규모 대용량 DB 생성기 (2026-12-20, 구현 IM-911~IM-916)

> **2026-12-24 바뀐 것:** 이 도구가 만든 `shop-scale`은 명명규칙을 바꾸기 전의 테이블 이름이라 최신 코드와 맞지 않는다. 대용량 시험의 기준 DB는 같은 데이터에 새 이름을 적용한 `perf5-work` 하나다. `shop-scale`은 외장 SSD의 `db_archive`에 보관한다. 되살리는 방법과 보관 규칙은 `docs/pdf/구현/로컬DB_사용법.pdf` 9~11장에 있다. 아래 순서로 다시 만들려면 스크립트의 테이블 이름부터 새 이름으로 고쳐야 한다.

별도 컨테이너 `shop-scale`(포트 3320)에 연도별 매출 규모의 가상 데이터를 만든다. 로컬 데모 DB(3306)와 화면 테스트 DB는 건드리지 않는다.

순서 (저장소 루트에서, `.env` 필요):

1. `SHOP_MYSQL_CONTAINER=shop-scale MYSQL_PORT=3320 docker compose -p shopscale up -d`
2. 백엔드를 그 DB로 한 번 띄워 Flyway 적용, `demoSeed` → `demoOrders` → `demoProducts`를 `MYSQL_PORT=3320`으로
3. `python3 catalog.py` 시즌별 상품 300개씩(23FW~26FW, 사진은 2026만), 23FW는 `catalog.SEASONS`를 그 시즌만으로 바꿔 한 번 더
4. `python3 members.py` 회원 50만 (2020-03 ~ 2026-12, 연도별 매출 비율로 가입)
5. `python3 gen_orders.py` 2024-01 ~ 2026-12-19 주문 (반달 묶음, 약 1시간 10분)
6. `python3 finish.py stock stats` 재고 = 원장 합계, 일별 통계(2020~2023 매출은 통계만)
7. 백엔드 `MYSQL_PORT=3320`으로 띄워 `checks.sh`로 매일 검증 실행

방식: 백엔드 서비스가 만든 데모 주문·상품·회원 행 묶음을 템플릿으로, MySQL 안에서 `INSERT … SELECT`로 복제한다
(번호·날짜·회원·SKU·금액만 바꿈, `clone.py`). 템플릿: 구매 확정 주문 24, 출고 전 취소 4, 반품 14, 배송 완료 3, 배송 중 40, 출고 대기 37, 회원 6.


## C42-010 발표 날짜 연결 초안 (2026-12-26)

기존 193만 주문을 유지하는 새 진입점은 `python3 -B tools/scale_db/expo_draft.py`다.
DB에 접속하지 않고 날짜별 계획 JSON만 출력한다. `--until 2026-12-28T09:00:00`으로 아침 부분을 포함한다.
`--emit preflight`는 V342·새 이름 필수 칸 검사 SELECT, `--emit aggregate`는 정식 집계 프로시저 호출문을 출력한다.
생성 서비스 어댑터와 실제 V341/V342 확인은 아직 연결되지 않아 실행용 생성기로 쓰면 안 된다.
위의 옛 생성/복제/마무리 경로는 사용하지 않는다. 제약 해제·기초 원장 덮어쓰기·통계 직접 쓰기는 재사용하지 않는다.
검사 SQL·복구 기준·구체적인 실행 차례는 [C42-010 실행과 복구](../../docs/settlement-audit/C42-010/실행과복구.md)를 따른다.
