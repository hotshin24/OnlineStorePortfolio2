# 17. JDBC (24번 세션, 2026-12-25)

코드 경로는 따로 적지 않으면 `backend/src/main/java/com/shop/`부터다. 숫자는 2026-12-25의 `main`(`f1cbb996`)에서 셌다. 시험은 다시 돌리지 않았다.

**먼저 분명히 할 것.** 이 프로젝트에서 업무 SQL을 JDBC로 직접 쓴 곳은 없다. MyBatis가 JDBC를 대신 부른다. `JdbcTemplate`을 쓰는 클래스는 `NamedLock` 하나다. 그래도 JDBC를 알아야 하는 까닭은, 트랜잭션과 잠금이 모두 **연결 하나**에 걸리기 때문이다.

## 이 글에서 배우는 것

1. 연결, 문장, 결과: JDBC의 세 부품
2. MyBatis와 `@Transactional`이 그 아래에서 하는 일
3. 연결 풀, 그리고 연결 10개가 뜻하는 것
4. `#{}`와 `${}`: SQL 주입
5. 유일하게 직접 쓴 곳: `GET_LOCK`

## 1. 무엇이 문제였나

자바 프로그램과 MySQL은 서로 다른 프로그램이다. 자바가 "재고 1개를 줄여라"라고 하려면 네트워크로 접속하고, 글자로 된 SQL을 보내고, 돌아온 표를 자바 객체로 바꿔야 한다. JDBC는 이 일을 어느 DB에나 같은 모양으로 하게 한 자바의 약속이다.

약속만으로는 불편하다. 재고 한 행을 읽는 데 이만큼 쓴다.

```java
// 설명용 예시. 이 프로젝트의 코드가 아니다
Connection con = dataSource.getConnection();
try (PreparedStatement ps = con.prepareStatement("SELECT NORMAL_QTY FROM INV_STOCK WHERE STOCK_ID = ? FOR UPDATE")) {
    ps.setLong(1, 12L);
    try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) qty = rs.getInt("NORMAL_QTY");
    }
} finally {
    con.close();
}
```

SQL이 수백 개면 이 앞뒤가 수백 번 되풀이된다. 하나라도 닫지 않으면 연결이 새고, 결국 서버가 멈춘다.

## 2. 개념

| 부품 | 하는 일 |
|---|---|
| `DataSource` | 연결을 주는 곳. 보통 연결 풀이다 |
| `Connection` | DB와 이어진 선 하나. **트랜잭션과 잠금은 이 선에 걸린다** |
| `PreparedStatement` | `?`가 든 SQL. 값은 따로 채운다 |
| `ResultSet` | 돌아온 행을 한 줄씩 읽는 커서 |
| `SQLException` | DB 오류. MySQL의 번호가 들어 있다(1062 중복, 1213 교착, 3819 CHECK 위반) |

**자동 커밋.** JDBC 연결은 처음에 자동 커밋이 켜져 있어 SQL마다 바로 커밋된다. 트랜잭션을 여는 것은 곧 `setAutoCommit(false)`다. 스프링의 `@Transactional`이 하는 일의 핵심이 이것이다.

**연결 풀.** 접속을 새로 맺는 일은 비싸다. 미리 맺어 둔 연결을 빌려 쓰고 돌려준다. 이 프로젝트는 스프링 부트의 기본인 HikariCP다.

## 3. 이 프로젝트의 코드

### 3-1. 층으로 보기

```
OrderCreateService
   │ mapper.insertOrder(order)
OrderMapper (인터페이스)  ← MyBatis가 만든 프록시
   │ XML에서 id="insertOrder"인 SQL을 찾음
   │ AuditInterceptor가 만든 사람 칸을 채움
MyBatis Executor
   │ #{memberId} → ?   그리고 ps.setLong(…)
JDBC (Connector/J)
   │ 지금 트랜잭션의 Connection으로
MySQL
```

우리는 XML의 SQL만 쓰고, 1장의 앞뒤 코드는 MyBatis가 맡는다. XML의 `useGeneratedKeys="true" keyProperty="orderId"`는 JDBC의 "자동으로 매겨진 번호 돌려받기"를 쓰라는 표시다. INSERT가 끝나면 `order.orderId`에 새 번호가 들어 있다. 다음 INSERT(주문 상세)가 그 번호를 쓴다.

### 3-2. 접속 설정

```yaml
# backend/src/main/resources/application.yml
url: jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/${MYSQL_DATABASE:shop}?characterEncoding=UTF-8&connectionTimeZone=Asia/Seoul&forceConnectionTimeZoneToSession=false&allowPublicKeyRetrieval=true&useSSL=false
```

- `characterEncoding=UTF-8`: 한글만의 문제가 아니다. 함수 인덱스는 연결의 문자셋이 다르면 조회식과 맞지 않아 쓰이지 않는다(IM-15 A의 주석).
- `connectionTimeZone=Asia/Seoul`: 처음에는 `+09:00`으로 적었는데 주소에서 `+`가 공백으로 읽혀 이름으로 바꿨다.
- `useSSL=false`: 로컬 설정이다. DB가 다른 컴퓨터에 있는 운영에서 그대로 쓰면 안 된다.

앱이 쓰는 계정(`shop_app`)에는 테이블을 만들거나 고칠 권한이 없다. 테이블을 만드는 계정은 Flyway만 쓴다(SY-29 A).

### 3-3. 연결은 트랜잭션 동안 하나

```
tx.execute(…) 시작 → 풀에서 연결을 하나 빌림 → autoCommit 끄기 → 스레드에 묶음
   members.lockForOrder   ┐
   mapper.insertOrder     ├ 모두 같은 연결을 씀 → 같은 트랜잭션
   stock.reserve          ┘
끝 → commit 또는 rollback → autoCommit 되돌리고 풀에 돌려줌
```

서비스와 매퍼가 연결을 인자로 주고받지 않는데도 같은 트랜잭션인 까닭은, 스프링이 연결을 **스레드에 묶어** 두기 때문이다. 다른 스레드에서 매퍼를 부르면 다른 연결이고 다른 트랜잭션이다. AI 도구 네 개를 함께 돌릴 때(`AiRunExecutor.fork`) 도구마다 연결이 따로인 까닭도 이것이다.

### 3-4. 연결 열 개

HikariCP의 최대 크기를 따로 정하지 않았으므로 기본값 10이다. 13번 세션의 관제 설계도 10으로 적었다. 요청 100개가 한꺼번에 와도 DB와 이야기하는 것은 열 개씩이다. 그래서 규칙이 생긴다.

- **트랜잭션 안에서 결제사를 부르지 않는다.** 결제사가 10초 걸리면 연결 하나가 10초 묶인다. 결제 승인을 둘로 나눈 까닭이다(`02` 5장).
- **`REQUIRES_NEW`는 연결을 하나 더 쓴다.** 바깥 연결을 쥔 채 새로 빌린다.
- **AI 조회는 두 개까지만.** `AiCallPermits`가 도구의 DB 조회를 동시에 둘로 막아 주문이 쓸 연결을 남긴다.

연결을 늘리면 빨라질까? 교착이 있던 때 10개를 30개로 늘려 본 기록이 있다. 오류가 줄지 않고 21%로 **늘었다**(F-43). 기다리던 요청까지 한꺼번에 같은 재고 행으로 몰렸기 때문이다. 병목이 연결이 아니라 행 하나일 때는 연결을 늘려도 소용없다.

### 3-5. `#{}`와 `${}`

| 모양 | 하는 일 | 안전한가 |
|---|---|---|
| `#{categoryPath}` | `?`로 바꾸고 값을 따로 보냄 | 값이 SQL로 읽히지 않는다 |
| `${table}` | 글자를 SQL에 그대로 끼움 | 고객의 글이 들어가면 SQL 주입이 된다 |

값은 `#{}`로 보낸다. `${}`는 매퍼 여섯 파일(상품 마스터, 매일 검증 둘, 공통코드 검사, 영업일 달력, 배치 실행)에 있고 **테이블, 칸, 프로시저의 이름**에만 쓴다. 이름은 `?`로 보낼 수 없기 때문이다.

```xml
<!-- resources/mapper/product/ProductMasterMapper.xml -->
SELECT * FROM ${table} WHERE ${idCol} = #{id} AND DELETED_AT IS NULL
```

상품 마스터의 이름은 요청에서 오지 않는다. 서비스가 코드에 적힌 허용 목록에서 고른다(IM-481 A의 반영). 영업일 달력도 XML의 주석에 "고정 값만 들어온다"고 적혀 있다. 나머지 네 파일은 이 글에서 부르는 쪽까지 하나씩 따라가 확인하지는 않았다. `${}`를 볼 때는 언제나 "이 글자가 어디서 오나"를 따라가 본다.

### 3-6. 유일하게 직접 쓴 곳: 이름 잠금

아직 행이 없으면 행을 잠글 수 없다. 결제사 설정에서 "기간이 겹치는 행을 넣지 못하게" 하려면, 겹치는지 보고 넣는 사이에 다른 요청이 끼어들지 못해야 한다. MySQL의 `GET_LOCK`은 행이 아니라 **이름**을 잠근다.

```java
// common/persistence/NamedLock.java
for (String n : sorted) {
    Integer got = jdbc.queryForObject("SELECT GET_LOCK(?, ?)", Integer.class, n, WAIT_SECONDS);
    if (got == null || got != 1) throw new BusinessException(ErrorCode.RESOURCE_BUSY, "같은 대상을 다른 요청이 처리하고 있습니다. 잠시 뒤 다시 하세요.");
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCompletion(int status) {
            try {
                jdbc.queryForObject("SELECT RELEASE_LOCK(?)", Integer.class, n);
```

JDBC를 이해해야 읽히는 코드다. 이 잠금은 **트랜잭션이 아니라 연결에** 걸린다. 커밋해도 풀리지 않는다. 풀지 않고 연결을 풀에 돌려주면, 다음에 그 연결을 빌린 요청이 잠금을 쥔 채 시작한다. 그래서 커밋이나 되돌리기가 끝난 뒤, 연결이 아직 이 스레드에 묶여 있을 때 같은 연결로 푼다. 첫 줄에서 트랜잭션이 없으면 오류를 내는 것도 같은 까닭이다. 트랜잭션이 없으면 두 SQL이 서로 다른 연결로 나갈 수 있다.

### 3-7. 오류 번호를 뜻으로

JDBC의 오류는 `SQLException`과 번호다. 스프링이 뜻이 있는 예외로 바꾼다.

| MySQL 번호 | 스프링 예외 | 응답 |
|---|---|---|
| 1062 중복 | `DuplicateKeyException` | 409 `DUPLICATE` |
| 3819 CHECK 위반 | `DataIntegrityViolationException` | 422 `CONSTRAINT_VIOLATION`과 제약 이름 |
| 1213 교착, 1205 대기 초과 | `PessimisticLockingFailureException`의 자식 | 주문과 결제는 다시 해 보고, 그래도 안 되면 409 `LOCK_CONFLICT_RETRY` |

## 4. 다른 방법과 고른 까닭

IM-3에서 셋을 견줬다.

| 안 | 장점 | 단점 |
|---|---|---|
| **A MyBatis (고름)** | 국내에서 많이 씀. 잠금과 조건부 UPDATE가 SQL 그대로 보임. 조건이 바뀌는 검색에 강함 | 칸 이름을 틀려도 실행 전에는 모름. 결과를 담는 클래스를 손으로 씀 |
| B jOOQ | 테이블과 칸 이름을 컴파일 때 검사 | 국내 사례가 적음. 코드 생성 단계가 더해짐 |
| C `JdbcClient` / `JdbcTemplate` | 의존성이 가장 적고 SQL이 그대로 보임 | 값 옮기기와 조건 조립을 모두 손으로 |

기록된 이유: "설계의 핵심이 잠금 순서와 조건부 UPDATE라 SQL이 그대로 보이는 쪽이 맞고, 현업 표준이라 포트폴리오를 보는 사람이 읽기 쉽습니다."

JPA는 이보다 앞서 쓰지 않기로 정해져 있었다. 질문 문구에 "JPA는 쓰지 않기로 이미 정했습니다"라고 적혀 있고, 그때의 까닭을 적은 결정은 없다. 까닭은 사용자가 12-25에 말했다. MyBatis가 교육과정에 있었고, SQL을 직접 써서 DB와 자바가 이어지는 원리를 알고 싶었다. JPA와의 비교는 `45`에 있다.

`NamedLock`만 `JdbcTemplate`인 까닭의 기록도 없다. 코드로 보면 결과가 숫자 하나이고 어느 도메인의 매퍼에도 속하지 않는다.

## 5. 장점과 단점

- 장점: 잠금 SQL이 XML에 그대로 있어 실행 계획을 바로 떠 볼 수 있다.
- 단점: 칸 이름이 바뀌면 컴파일은 되고 실행할 때 깨진다. 12-21에 1차 이름 2,432개를 바꿀 때 매퍼를 모두 고쳤고, 시험이 놓친 곳을 화면 시험에서 찾은 일도 있었다(12-19 물리명 정리에서 1곳).
- 단점: `ResultSet`의 숫자 타입이 드러난다. MySQL의 `SUM`은 자바에서 `BigDecimal`이 되므로 SQL에 `CAST(… AS SIGNED)`를 적은 곳이 있다(`StockMapper.xml`의 `sumOrderable`).

## 6. 틀렸던 것

- **오류 번호표의 빈칸.** 스프링 JDBC 7.1.0의 MySQL 오류표에 1048(빈 값), 1406(너무 긴 값), 3751(함수 인덱스 값 잘림), 3819(CHECK 위반)가 없어, CHECK 위반이 500으로 나갔다. 표를 `src/main/resources/sql-error-codes.xml`로 보탰다(12-06, 백엔드 공통 기반을 만들 때).
- **IM-1021.** DB의 오류 문구에는 저장하려던 값이 들어 있을 수 있다. 중복 오류를 그대로 로그에 적으면 닉네임이나 이메일이 남는다. `DbErrors`가 제약 이름과 오류 번호만 남기게 했다.
- **F-43.** 연결 수를 늘리면 나아질 것이라는 짐작이 틀렸다(3-4).

## 7. 확인하는 법

| 시험 | 무엇을 보나 |
|---|---|
| `AuditAndRowVersionTest` "DB 제약 위반은 스프링 예외로 바뀐다" | 3-7 |
| `ErrorResponseTest` "겹친 값은 응답에도 로그에도 남지 않고 제약 이름과 오류 번호만 남는다" | IM-1021 |
| `LockConflictRetryTest` "교착이 한 번 나면 다시 실행해 성공한다" | 1213을 받은 뒤 |
| `MigrationTest` | 앱 연결의 `transaction_isolation`이 `READ-COMMITTED`인지 |
| `AppAccountPrivilegeTest` | 앱 계정이 할 수 없는 일 |

결과: 12-19의 547개 통과 기록과, 뒤에 더한 것은 각 커밋의 기록에 있다. 이 글에서 다시 돌리지 않았다.

자기 시험용 DB에서 이름 잠금이 연결에 걸리는 것을 볼 수 있다(돌려 보지 않은 예).

```sql
START TRANSACTION;
SELECT GET_LOCK('study', 1);     -- 1
COMMIT;
SELECT IS_USED_LOCK('study');    -- 커밋했는데도 내 연결 번호가 나온다
SELECT RELEASE_LOCK('study');    -- 1
```

## 8. 교재와 잇기

JDBC 자체(`Connection`, `PreparedStatement`)를 다룬 자리는 가진 교재의 글자에서 **찾지 못했다**(서블릿/JSP PDF, 스프링의 정석 2~5장, 자바의 정석 슬라이드를 "JDBC", "Connection"으로 찾음). 스캔이 빠졌거나 그림으로 든 것일 수 있다. 이어지는 자리는 아래와 같다.

| 교재 | 자리 | 이 글의 어디 |
|---|---|---|
| 『스프링의 정석 기초편』 3장 PDF | DAO와 계층 분리 28~31, 커밋과 롤백 35, **자동 커밋 36**, `TransactionManager` 55~57 (56쪽에 연결을 얻고 돌려주는 `DataSourceUtils`) | 2장, 3-3 |
| 같은 책 4장 PDF | MyBatis 1~8 (2쪽에 JDBC와의 관계), DAO 작성 9~13, **`#{}`와 `${}` 14**, 동적 쿼리 30~33 | 3-1, 3-5 |
| 『자바의 정석 4판』 슬라이드 8장 | try-with-resources 22, 연결된 예외 26~28 | 1장, 3-7 |
| 『친절한 SQL 튜닝』 6장 (스캔 6~7장 묶음, Oracle 기준) | DB Call 18번째 쪽~, Array Processing 24번째 쪽~ | 되풀이 호출 줄이기 (`15` 3-3) |

## 9. 한 장 요약

| 칸 | 내용 |
|---|---|
| 문제 | SQL마다 접속, 값 채우기, 닫기가 되풀이됨 |
| 최초 설계 | JPA를 쓰지 않음 |
| 발견한 문제 | 오류 번호표의 빈칸, 오류 문구에 든 값, 이름 잠금은 커밋으로 풀리지 않음 |
| 대안 | jOOQ, `JdbcClient` |
| 선택 이유 | 처음: 교육과정에서 배움, 원리를 알고 싶음 (`45`). 셋을 견줄 때: 잠금 SQL이 그대로 보임 (IM-3 A) |
| 코드 | 매퍼 XML 68개, `NamedLock`, `DbErrors`, `sql-error-codes.xml` |
| DB 연결 | HikariCP 최대 10(기본값), READ COMMITTED |
| 흐름 | 3-1, 3-3 |
| 검증 | 7장 |
| 한계 | 연결 풀 크기를 재서 정한 적은 없음 |
| 결정 | IM-3, IM-787, IM-1021, PYC-105, SY-29 |
| 면접 한 문장 | "업무 SQL은 MyBatis로 쓰지만, 트랜잭션과 이름 잠금은 연결 하나에 걸린다는 것을 알고 코드를 짰습니다." |

## 10. 스스로 답해 보기

1. `@Transactional` 메서드 안에서 새 스레드를 만들어 매퍼를 부르면 같은 트랜잭션인가? → 아니다. 연결은 스레드에 묶여 있다.
2. `GET_LOCK`을 잡고 커밋만 하면 무슨 일이 생기나? → 잠금이 연결에 남아, 그 연결을 다음에 빌린 요청이 쥔 채 시작한다.
3. `PreparedStatement`가 SQL 주입을 막는 원리는? → SQL의 모양을 먼저 정하고 값은 따로 보낸다. 값 안의 따옴표가 문장을 바꾸지 못한다.
4. 연결을 10개에서 100개로 늘리면? → 병목이 연결이면 나아지고, 같은 재고 행을 기다리는 것이면 나빠질 수 있다. 재 보고 정한다.
