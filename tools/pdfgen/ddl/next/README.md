# 2~4차 DDL 만들기 (2번 세션, 2026-12-25)

1차 파일 V1~V49는 고치지 않는다. 2~4차는 새 V 파일로만 더한다. 도구는 `tools/pdfgen/ddl/gen_next.py`다.

## 무엇이 저절로 되나

도구는 저장소의 V 파일을 번호 순서로 읽어 지금 DB의 모양을 만들고, 단일 출처(`data.py`)와 견준다.

| 단일 출처에서 한 일 | 새 파일에 들어가는 것 |
|---|---|
| 새 테이블을 `plan.py`에 적음 | `CREATE TABLE` |
| 이미 있는 테이블에 칸, 코드 값, 인덱스를 더하거나 고침 | `ALTER TABLE` (칸 추가, CHECK 바꾸기, 인덱스, 설명) |
| 자식과 부모가 모두 생김 | FK. 1차 표가 기다리던 28개도 부모가 생기는 파일에 들어간다 |
| 새 테이블이 쓰는 코드 그룹·값 | `INSERT` (`'codes': True`로 적은 파일). 있던 값의 이름을 고치는 것은 만들지 않는다 |

1차 표가 기다리던 칸에 값이 이미 들어 있으면, 파일 맨 앞의 확인에서 아무것도 만들지 않고 멈춘다.

**칸을 지우거나 이름을 바꾸는 것은 만들지 않고 멈춘다.** 데이터가 없어지므로 손으로 쓴 파일과 사용자 승인이 필요하다.

## 순서 (8·9·10번)

1. 사용자가 승인한 것만 `data.py`에 넣는다.
2. 2번에게 V 번호를 받아 `plan.py`에 파일 하나를 더한다. `basis`에 승인 결정 번호를 적는다. 비어 있으면 멈춘다.
3. `python3 tools/pdfgen/ddl/gen_next.py --stub`: 옮길 CHECK·인덱스 문장이 `next/sql_<폴더>.py`에 `None`으로 생긴다. SQL을 적는다. 형식은 `ddl/sql_DLV.py`와 같다. **1차 테이블의 문장이 바뀐 것도 여기에 적고, `ddl/sql_*.py`는 고치지 않는다.**
4. `python3 tools/pdfgen/ddl/gen_next.py --check`: 문제가 0개가 될 때까지 고친다. "배정하지 않은 차이"는 그 테이블을 맡을 파일의 `changes`에 적는다.
5. `python3 tools/pdfgen/ddl/gen_next.py --out db/migration`: 파일을 만든다. `next`에 합치기 전의 자기 파일만 `--rewrite <파일>`로 다시 쓴다. 합친 뒤에는 새 번호로 더한다.
6. 임시 MySQL에 넣어 본다(시험 차례).

`plan.py`의 한 칸은 이렇게 쓴다(설명용 예시).

```python
{'file': 'V50__dlv_pickup.sql', 'basis': '승인한 결정 번호',
 'tables': [('dlv', 'DLV_PICKUP_REQUEST'), ('dlv', 'DLV_PICKUP')],
 'changes': [('DLV_SHIPMENT_REQUEST', 'CK_DLV_SHIPMENT_REQUEST_SHIPMENT_REQUEST_REASON_CD')]},
```

## 지킬 것

- **`next`에서 `gen.py`, `codes.py`, `seed.py`의 출력을 `db/migration`에 쓰지 않는다.** 2~4차 때문에 바뀐 `data.py`를 읽어 1차 파일이 달라진다. 1차 파일은 `main`에서만 바뀌고, 하루 한 번 합칠 때 들어온다.
- 번호는 2번이 준다: 2차 V50~89, 3차 V90~129, 4차 V130~169. **`next`의 번호는 작업용이다.** `main`에 올릴 때 올리는 순서대로 다음 번호를 다시 준다. Flyway는 뒤 번호가 먼저 적용된 DB에 앞 번호를 받지 않기 때문이다. `outOfOrder`는 켜지 않는다.
- **`next`의 DB는 늘 새로 만든다.** 쓰던 DB에 이어서 적용하지 않는다.
- 시험: `python3 tools/pdfgen/ddl/test_gen_next.py` (DB 없음).

## 아직 없는 것

- 2~4차 정책값과 기준 행(배치 작업, 권한, 알림 템플릿)을 새 파일로 내보내는 것. 공통코드의 참조 그룹이 뒤 차수라 1차에서 비워 둔 속성 칸(비주문 출고의 정산 계정)도 손으로 채운다
- `verify.py`, 테스트 데이터 도구가 V50 이후를 함께 읽는 것
- 이 도구가 만든 파일을 실제 MySQL에 넣어 본 일. 지금은 글자로만 확인했다
