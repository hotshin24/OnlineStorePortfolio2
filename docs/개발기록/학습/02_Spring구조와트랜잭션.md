# 02 Spring 구조와 트랜잭션

3번 세션(백엔드), 2026-12-25. 코드는 `backend/src/main/java/com/shop/` 아래이고, 아래의 경로는 여기서부터 적었다. 코드 조각에서 `…`은 줄인 곳이다.

## 이 글에서 배우는 것

1. 요청 하나가 지나가는 길과 계층
2. 의존성 주입과 빈
3. 프록시와 `@Transactional`
4. 트랜잭션 전파
5. 트랜잭션 밖에 둘 것
6. 격리 수준
7. MyBatis와 인터셉터
8. 오류 처리

---

## 1. 요청 하나가 지나가는 길

### 무엇이 문제였나

고객이 코트 1벌을 주문한다. 서버가 할 일은 많다. 로그인한 사람인지 확인하고, 화면의 값을 읽고, 팔 수 있는 상품인지 보고, 금액을 다시 계산하고, 테이블 여섯 개에 행을 넣고, 재고를 잡는다. 이것을 한 메서드에 다 적으면 어디를 고쳐야 하는지 찾기 어렵다.

### 개념: 계층

일을 성격대로 나눠 층을 둔다.

| 층 | 하는 일 | 이 프로젝트의 자리 |
|---|---|---|
| 필터 | 누구인지 확인. 어느 메서드가 불릴지는 모름 | `common/security/ActorFilter`, `admin/web/AdminSessionFilter` |
| 인터셉터 | 불릴 메서드를 알고 권한을 봄 | `admin/web/AdminPermissionInterceptor` |
| 컨트롤러 (`api`) | 주소, 머리글, 본문을 읽고 답을 만듦. 업무 규칙은 없음 | `order/api/OrderController` |
| 서비스 (`service`) | 업무 규칙과 트랜잭션 | `order/service/OrderCreateService` |
| 매퍼 (`mapper`) | SQL | `order/mapper/OrderMapper`와 `resources/mapper/order/OrderMapper.xml` |

### 이 프로젝트의 코드

컨트롤러는 짧다. 값을 꺼내 서비스에 넘기고, 새로 만들었으면 201, 이미 있던 주문이면 200으로 답한다.

```java
// order/api/OrderController.java
@PostMapping
public ResponseEntity<OrderView> create(@AuthenticationPrincipal Jwt jwt,
                                        @RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                        @RequestHeader(value = REQUEST_KEY_HEADER, required = false) String requestKey,
                                        @Valid @RequestBody OrderCreateRequest body, HttpServletRequest http) {
    long memberId = Long.parseLong(jwt.getSubject());
    OrderCreateService.Result r = create.create(memberId, channel, requestKey, http.getRemoteAddr(), body);
    return ResponseEntity.status(r.created() ? HttpStatus.CREATED : HttpStatus.OK).body(query.detail(memberId, r.orderNo()));
}
```

회원 번호를 본문에서 받지 않고 토큰(`jwt`)에서 꺼내는 것이 중요하다. 본문에서 받으면 남의 번호를 적어 보낼 수 있다.

### 다른 방법과 고른 까닭

폴더는 "계층 → 도메인"이 아니라 "도메인 → 계층"으로 나눴다(`com.shop.order.service`). 결정 IM-17 A이고, 까닭은 "설계가 이미 도메인으로 나뉘어 있고, 도메인 사이의 조건을 어느 서비스가 맡는지 분명해진다"였다.

---

## 2. 의존성 주입과 빈

### 무엇이 문제였나

결제 코드는 결제사를 불러야 한다. 그런데 이 프로젝트에는 결제사 계약이 없다. 코드 안에서 `new TossClient()`라고 적으면 계약 전에는 시험할 수 없고, 시험할 때마다 진짜 결제사를 부르게 된다.

### 개념

- **빈(bean):** 스프링이 대신 만들어 들고 있는 객체. 보통 종류마다 하나만 만들어 모두가 함께 쓴다.
- **의존성 주입(DI):** 필요한 객체를 스스로 만들지 않고 밖에서 받는 것. 이 프로젝트는 모두 생성자로 받는다. `@Autowired`를 붙인 칸은 하나도 없다.
- 받는 타입을 **인터페이스**로 두면, 무엇이 들어올지는 설정이 정한다.

### 이 프로젝트의 코드

```java
// payment/pg/PgClient.java
public interface PgClient {
    boolean supports(String pgCd);
    PgPayment confirm(String pgCd, String paymentKey, String orderId, long amount);
    …
}

// payment/pg/FakePgClient.java
@Component
@ConditionalOnProperty(name = "shop.payment.pg.client", havingValue = "fake")
public class FakePgClient implements PgClient { … }

// payment/service/PaymentService.java
PgClient pg(String pgCd) {
    return pgClients.stream().filter(c -> c.supports(pgCd)).findFirst()
            .orElseThrow(() -> new IllegalStateException("PG 어댑터가 없습니다: " + pgCd));
}
```

`PaymentService`는 `List<PgClient>`를 받는다. 스프링은 그 인터페이스를 구현한 빈을 모두 모아 준다. 결제사가 둘이 되어도 `PaymentService`는 고치지 않는다.

**지금 들어 있는 것은 가짜 결제사뿐이다.** 실제 결제사의 구현은 없다. 면접에서 "토스를 연동했다"고 말하면 틀린 말이다. "토스의 응답 모양에 맞춘 자리를 만들고 가짜로 시험했다"가 맞다.

시각도 같은 방법으로 받는다. `LocalDateTime.now()`를 바로 부르지 않고 `Clock` 빈을 받는다(`common/persistence/PersistenceConfig.clock()`). 시험에서는 원하는 시각의 시계를 넣어 "10분이 지난 뒤"를 기다리지 않고 시험한다.

### 다른 방법과 고른 까닭

결정 IM-54의 선택지는 셋이었다.

| 안 | 내용 | 장점 | 단점 |
|---|---|---|---|
| **A (고름)** | 토스의 응답 모양을 따르는 인터페이스와 가짜 구현 | 설계가 토스의 필드를 기준으로 적혀 있어 하나씩 대조할 수 있음 | 다른 결제사는 이 모양으로 바꾸는 변환이 필요 |
| B | 결제사에 중립인 인터페이스 | 여러 결제사에 공평 | 토스 필드의 처리 규칙이 어댑터 안으로 숨어 설계와 대조하기 어려움 |
| C | 토스 시험 서버를 바로 부름 | 실제 응답으로 확인 | 외부 계정이 필요하고 시험이 바깥 서버에 기댐 |

---

## 3. 프록시와 `@Transactional`

### 무엇이 문제였나

주문을 만들 때 주문 행은 들어갔는데 재고를 잡다가 품절이 나면, 재고 없는 주문이 남는다. 여섯 테이블의 변경이 모두 되거나 모두 안 되어야 한다.

### 개념

- **트랜잭션:** 여러 SQL을 한 덩어리로 묶는 것. 끝까지 되면 커밋, 중간에 틀어지면 전부 되돌린다(롤백).
- **`@Transactional`:** 메서드 앞에서 트랜잭션을 열고, 끝나면 커밋하고, 실행 예외(`RuntimeException`)가 나오면 되돌리라는 표시.
- **프록시:** 스프링은 이 일을 하려고 우리 객체를 감싼 대리 객체를 만든다. 밖에서 부르면 프록시를 거쳐 트랜잭션이 열린다.

```
컨트롤러 ──▶ [프록시: 트랜잭션 열기] ──▶ 진짜 서비스 ──▶ [프록시: 커밋이나 되돌리기]
```

그래서 **같은 객체 안에서 자기 메서드를 부르면 트랜잭션이 걸리지 않는다.** 프록시를 거치지 않기 때문이다. 이것을 자기 호출 문제라고 한다.

이렇게 본래 일의 앞뒤에 공통 일을 끼우는 방법을 AOP라고 한다. **이 프로젝트에서 우리가 만든 `@Aspect`는 없다.** AOP는 `@Transactional`이 쓰는 것이 전부다. 관리자 권한은 스프링 MVC의 인터셉터, 만든 사람과 시각은 MyBatis의 인터셉터가 맡는데, 둘 다 스프링 AOP가 아니다.

### 이 프로젝트의 코드

한 메서드 안에서 트랜잭션을 두 번 열어야 하는 곳은 표시 대신 `TransactionTemplate`을 쓴다. 어디서 열고 닫는지가 코드에 그대로 보인다(5장의 결제 승인).

배치 등록부는 프록시를 일부러 다룬다. `@BatchJob`이 붙은 메서드를 찾을 때는 진짜 클래스를 보고, 부를 때는 프록시에서 부를 수 있는 메서드로 바꿔 둔다.

```java
// batch/BatchJobs.java
public Object postProcessAfterInitialization(Object bean, String beanName) {
    Class<?> target = AopUtils.getTargetClass(bean);
    ReflectionUtils.doWithMethods(target, m -> {
        BatchJob a = AnnotationUtils.findAnnotation(m, BatchJob.class);
        if (a == null) return;
        …
        Entry before = jobs.put(a.value(), new Entry(bean, AopUtils.selectInvocableMethod(m, bean.getClass())));
        if (before != null) throw new IllegalStateException("같은 작업 코드가 두 번 등록됐습니다: " + a.value());
    });
    return bean;
}
```

---

## 4. 트랜잭션 전파

### 무엇이 문제였나

서비스가 다른 서비스를 부른다. 안쪽 메서드에도 `@Transactional`이 있으면 트랜잭션이 하나인가, 둘인가? 경우마다 답이 달라야 한다.

- 재고를 잡는 일은 주문과 **함께** 되돌려져야 한다.
- 로그인 실패 기록은 로그인이 거절되어도 **남아야** 한다.

### 개념

전파(propagation)는 "이미 열린 트랜잭션이 있을 때 어떻게 할까"를 정한다.

| 값 | 뜻 | 이 프로젝트에서 쓰는 곳 |
|---|---|---|
| `REQUIRED` (기본) | 있으면 함께, 없으면 새로 | 대부분의 서비스 |
| `MANDATORY` | 꼭 있어야 함. 없으면 오류 | 재고 확보 `StockCommitmentService` 등 47곳 |
| `REQUIRES_NEW` | 늘 새로. 바깥이 되돌려져도 남음 | 접속 기록 `AccessLogWriter`, 작업 로그 `ActionLogWriter` |
| `NESTED` | 저장점을 만들어 그 부분만 되돌림 | 알림 결과를 업무 행에 반영 `NotificationSender` |

### 이 프로젝트의 코드

```java
// inventory/service/StockCommitmentService.java
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class StockCommitmentService { … }
```

`REQUIRED`로 두면 누군가 트랜잭션 없이 불렀을 때 재고만 따로 커밋된다. `MANDATORY`는 그런 실수를 부르는 순간 오류로 알려 준다.

반대로 같은 로그라도 함께 커밋해야 하는 경우가 있다.

```java
// admin/service/ActionLogWriter.java
@Transactional(propagation = Propagation.REQUIRES_NEW)
public long writeWithReason(…) { … }

/** 로그가 곧 업무 상태일 때: 작업과 같은 트랜잭션에 넣어, 작업이 되돌려지면 로그도 남지 않게 한다 */
@Transactional(propagation = Propagation.MANDATORY)
public long writeWithReasonTogether(…) { … }
```

### 다른 방법과 고른 까닭

결정 IM-39에서 셋을 비교했다. `REQUIRED`는 재고만 커밋되는 실수를 막지 못하고, `REQUIRES_NEW`는 주문이 실패해도 예약이 남아 치우는 일이 따로 필요했다. 그래서 `MANDATORY`를 골랐다.

### 틀렸던 것

개인정보 유출 통지에서, 발송을 저장하다 실패했는데 "보냄"이라는 작업 로그만 따로 커밋된 적이 있다. 그 로그가 곧 "이미 보냈다"는 표시라 다시 보낼 수 없었다. 로그를 `REQUIRES_NEW`로 쓴 것이 원인이었다. 위의 `writeWithReasonTogether`를 만들어 함께 커밋하고 함께 되돌리게 고쳤다. 시험은 `AdminPiiBreachTest`에 있다.

배울 점: "로그는 따로 커밋한다"는 규칙이 늘 맞지는 않는다. **그 기록이 업무의 상태로 쓰이는지**를 먼저 본다.

`REQUIRES_NEW`는 공짜가 아니다. 바깥 트랜잭션이 연결을 쥔 채 새 연결을 하나 더 쓴다. 연결이 모자라면 서로 기다릴 수 있다. 이 프로젝트에서 그 상황을 따로 재지는 않았다.

---

## 5. 트랜잭션 밖에 둘 것

### 무엇이 문제였나

결제 승인은 결제사를 불러야 한다. 결제사가 10초 걸리면, 트랜잭션 안에서 부른 경우 그 10초 동안 주문 행을 잠그고 DB 연결도 쥐고 있다. 동시에 열 명만 결제해도 연결 10개가 모두 묶인다. 더 나쁜 것은, 결제사는 승인했는데 우리 쪽이 되돌려지면 **돈은 나갔는데 기록이 없다**는 점이다.

### 개념: 세 토막

```
T1  내가 이 결제를 맡았다고 저장하고 커밋   (잠깐)
    결제사 호출                            (트랜잭션 없음, 오래 걸려도 됨)
T2  결과를 저장하고 커밋                    (잠깐)
```

T1이 커밋되어 있으므로 결제사를 부르다 서버가 꺼져도 "승인을 요청했다"는 기록이 남는다. 나중에 배치가 결제사에 물어 결과를 맞춘다.

### 이 프로젝트의 코드

```java
// payment/service/PaymentService.java, confirm()
Step step = tx.execute(s -> claim(p0, req, card));                     // T1
if (step == Step.CALL_PG) {
    Outcome out;
    try {
        out = new Outcome(pg(p0.pgCd).confirm(p0.pgCd, req.paymentKey(), p0.paymentNo, req.amount()), null, null);
    } catch (PgDeclinedException e) {
        out = new Outcome(null, e, null);
    } catch (PgUnknownResultException e) {
        out = new Outcome(null, null, e);
    } catch (RuntimeException e) {                                     // 모르는 오류도 실패가 아니라 결과 불명
        …
    }
    Outcome result = out;
    LockConflictRetry.run("결제 승인 반영 " + p0.paymentNo, () -> tx.executeWithoutResult(s -> apply(p0, result)));   // T2
}
```

눈여겨볼 것 세 가지다.

1. 거절과 **결과 불명**을 다른 예외로 나눈다. 응답을 받지 못한 것은 실패가 아니다. 승인됐을 수도 있다.
2. T2가 교착으로 실패하면 T2만 다시 한다. 결제사는 다시 부르지 않는다.
3. 한 메서드에 트랜잭션이 둘이라 `@Transactional` 대신 `tx.execute`를 쓴다.

### 커밋 뒤에 할 일

환불은 "요청을 저장"하고 나서 결제사에 취소를 보낸다. 저장이 되돌려졌는데 취소가 나가면 안 되므로, 커밋된 뒤에 부르게 예약한다.

```java
// payment/service/RefundRequestService.java
if (TransactionSynchronizationManager.isSynchronizationActive())
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
            processor.processAfterCommit(id);
        }
    });
```

커밋과 콜백 사이에 서버가 꺼지면 콜백은 불리지 않는다. 그래서 배치가 남은 요청을 이어서 처리한다(결정 IM-89 A: "결품을 처리하자마자 환불이 나가고, 실패 복구는 이미 만든 배치 실행기에 맡깁니다").

파일은 DB와 함께 되돌려지지 않는다. 가격 엑셀의 원본은 저장한 뒤 "커밋되지 않으면 지운다"는 콜백을 단다(`product/service/PriceUploadService.save()`의 `afterCompletion`). 지우기 전에 서버가 꺼지면 파일이 남을 수 있다.

### 틀렸던 것 (F-48)

- **반영이 실패한 횟수를 세지 못함.** 결제사의 답을 저장하다 오류가 나면 트랜잭션이 되돌려진다. 그런데 "몇 번 시도했는지"를 같은 트랜잭션에서 세고 있어서 횟수도 함께 되돌려졌다. 한도에 닿지 않으니 끝없이 되풀이하고 사람에게 알리지도 않았다. 웹훅, 승인 조회, 취소 조회 세 곳이 같은 모양이었다. 되돌린 뒤 **다른 트랜잭션에서** 횟수를 보게 고쳤다(STB-64, STB-67). 실제 DB 시험은 `PaymentBatchTest`, `RefundTest`, `PaymentExceptionTest`에서 통과했다.
- 가짜 결제사로만 확인했다. 실제 결제사의 시간 초과나 순서가 뒤바뀐 통지는 겪어 보지 않았다.

---

## 6. 격리 수준

### 무엇이 문제였나

상품 담당자가 제조자 이름을 고치는 중이다. 같은 순간 "공개 시작" 배치가 그 상품을 공개하려고 기다린다. 담당자가 저장을 마쳤다. 그런데 공개된 상품 고시에 **고치기 전 제조자**가 찍혔다.

### 개념

격리 수준은 "다른 트랜잭션이 바꾼 것을 언제부터 볼까"를 정한다.

- **REPEATABLE READ (MySQL 기본):** 처음 읽은 순간의 사진(스냅샷)을 끝까지 본다. 같은 것을 두 번 읽으면 같은 값이다.
- **READ COMMITTED:** SQL 문장마다 그때까지 커밋된 것을 본다.

잠금을 기다리는 읽기(`FOR UPDATE`)는 격리 수준과 관계없이 최신 값을 읽는다. 문제는 그다음의 **보통 읽기**다.

```
배치:   읽기(사진 찍힘) ── 잠금 기다림 ───────────▶ 잠금 얻음 ── 제조자 읽기 → 옛 사진의 값
담당자:          제조자 고침 ── 커밋 ─┘
```

REPEATABLE READ에서는 기다리기 **전에** 사진이 찍혀 있으면, 기다린 뒤에도 옛 값을 본다. 잠금을 제대로 걸었는데도 틀린다.

### 이 프로젝트의 코드

```yaml
# backend/src/main/resources/application.yml
hikari:
  transaction-isolation: TRANSACTION_READ_COMMITTED
```

### 다른 방법과 고른 까닭 (IM-787)

| 안 | 내용 | 판단 |
|---|---|---|
| **A (고름)** | 앱 연결의 기본값을 READ COMMITTED로 | 새로 쓰는 코드도 함께 막힘. 이미 29곳이 따로따로 같은 선택을 하고 있었음 |
| B | 위험한 서비스에만 표시 | 새 코드마다 또 잊을 수 있음 |
| C | 조인한 테이블도 함께 잠금 | 잠금이 넓어져 기다림과 교착이 늘고, 잠금 앞의 읽기는 막지 못함 |

대가도 있다. 한 트랜잭션 안에서 같은 값을 두 번 읽으면 다를 수 있다. 이 프로젝트는 값이 바뀌면 안 되는 곳을 스냅샷이 아니라 행 잠금과 조건부 UPDATE로 지킨다.

주의: 이 설정은 **앱의 연결**에만 걸린다. DB 안에서 도는 예약 작업(이벤트)은 서버 기본값인 REPEATABLE READ로 돈다.

### 확인하는 법

`ProductDisplayTest.publishSeesContentCommittedWhileWaiting`: 한 스레드가 상품을 잠그고 제조자를 바꾼 채 멈추고, 다른 스레드가 공개 배치를 시작해 기다리게 한 뒤 커밋한다. 설정을 바꾸기 전에는 실패했고(옛 제조자가 찍힘) 바꾼 뒤 통과했다. 같은 방법으로 만든 가격 배치의 시험은 바꾸기 전에도 통과해서, 결함을 보인 것이 아니라 앞으로의 확인용으로 남겼다.

직접 해 보려면 MySQL 창 두 개로 한다(설명용 예시, 이 글을 쓰며 돌려 보지는 않았다. 자기 시험용 DB에서만 한다).

```sql
-- 창 1
SET SESSION TRANSACTION ISOLATION LEVEL REPEATABLE READ;
START TRANSACTION;
SELECT MANUFACTURER_NM FROM PRD_STYLE_CONTENT WHERE STYLE_ID = 1;   -- 사진이 찍힘
-- 창 2에서 같은 행을 UPDATE하고 COMMIT 한 뒤
SELECT MANUFACTURER_NM FROM PRD_STYLE_CONTENT WHERE STYLE_ID = 1;              -- 옛 값
SELECT MANUFACTURER_NM FROM PRD_STYLE_CONTENT WHERE STYLE_ID = 1 FOR UPDATE;   -- 새 값
ROLLBACK;
```

---

## 7. MyBatis와 인터셉터

### 무엇이 문제였나

모든 테이블에는 만든 사람, 만든 시각, 고친 사람, 고친 시각이 있다. 저장할 때마다 손으로 채우면 반드시 빠뜨린다.

### 개념

MyBatis는 SQL을 우리가 직접 쓰고, 값을 넣고 결과를 객체로 바꾸는 일만 맡긴다. **인터셉터**는 SQL이 나가기 직전에 끼어드는 자리다.

### 이 프로젝트의 코드

```java
// common/persistence/AuditInterceptor.java
@Component
@Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
public class AuditInterceptor implements Interceptor {
    public Object intercept(Invocation invocation) throws Throwable {
        …
        Actor actor = ActorContext.current();
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        for (Audited row : rows(param)) {
            if (type == SqlCommandType.INSERT) {
                if (row.getCreatedByTypeCd() == null) { row.setCreatedByTypeCd(actor.type()); row.setCreatedBy(actor.id()); }
                if (row.getCreatedAt() == null) row.setCreatedAt(now);
            } else {
                row.setUpdatedByTypeCd(actor.type()); row.setUpdatedBy(actor.id()); row.setUpdatedAt(now);
            }
        }
        return invocation.proceed();
    }
}
```

"지금 누구인지"는 `ActorContext`가 스레드에 묶어 둔 값(`ThreadLocal`)이다. 필터가 로그인을 확인하고 넣고, 요청이 끝나면 앞의 값으로 되돌린다. 톰캣은 스레드를 다시 쓰므로, 되돌리지 않으면 다음 손님의 주문에 앞사람의 번호가 찍힌다.

한계: 인자가 `Audited`를 물려받은 객체일 때만 채운다. 숫자나 글자만 넘기는 UPDATE는 채워지지 않는다. 또 `ThreadLocal`은 다른 스레드로 따라가지 않아, AI 실행처럼 스레드를 넘길 때는 직접 옮긴다(`ActorContext.runAs`).

JPA 대신 MyBatis를 쓴 처음 이유는 교육과정에 들어 있고 SQL을 직접 쓰며 원리를 알고 싶어서다(사용자 12-25). JPA와의 장단점 비교는 `45`에 있다. 12-05에 MyBatis, jOOQ, `JdbcClient`를 견준 것은 결정 IM-3 A다.

---

## 8. 오류 처리

### 개념

오류마다 컨트롤러에서 `try`를 쓰지 않는다. 서비스는 예외를 던지고, 한 곳에서 응답으로 바꾼다.

### 이 프로젝트의 코드

```java
// common/web/GlobalExceptionHandler.java
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(BusinessException.class)
    public ProblemDetail business(BusinessException e) {
        ProblemDetail p = problem(e.code(), e.getMessage());
        e.properties().forEach(p::setProperty);
        return p;
    }
    …
}
```

| 무슨 일 | 상태 | 화면이 할 일 |
|---|---|---|
| 업무 규칙 위반 (`BusinessException`) | `ErrorCode`가 정한 값 | 문구를 보여 줌 |
| 다른 사람이 먼저 고침 | 409 `ROW_VERSION_CONFLICT` | 다시 불러옴 |
| 교착이나 잠금 대기 초과 | 409 `LOCK_CONFLICT_RETRY` | 잠시 뒤 다시 |
| DB 제약 위반 | 422와 제약 이름 | 우리 코드가 미리 막지 못한 것이라 고칠 거리 |
| 모르는 오류 | 500 | - |

DB 오류의 원래 문구에는 저장하려던 값이 들어 있을 수 있다. 그래서 응답과 로그에는 제약 이름과 오류 번호만 남긴다(`common/persistence/DbErrors`).

예외가 나와도 되돌리면 안 되는 때가 있다. 로그인에 실패하면 예외로 거절하지만 실패 횟수는 저장되어야 한다. 그래서 `@Transactional(noRollbackFor = BusinessException.class)`를 쓴다(`member/service/AuthService.login()`).

---

## 확인하는 법

| 볼 것 | 시험 클래스 |
|---|---|
| 트랜잭션 없이 재고를 부르면 거부 | `StockCommitmentTest` |
| 앱 연결의 격리 수준 | `MigrationTest` |
| 기다린 뒤 새 값을 읽음 | `ProductDisplayTest` |
| 만든 사람·시각, 행 버전 | `AuditAndRowVersionTest` |
| 오류 응답의 모양 | `ErrorResponseTest` |
| 결제 승인과 결과 불명 | `PaymentTest`, `PaymentBatchTest` |

`cd backend && ./gradlew test --tests '*StockCommitmentTest'`처럼 하나만 돌린다. Docker가 켜져 있어야 한다.

## 스스로 답해 보기

1. **같은 클래스의 `@Transactional` 메서드를 안에서 부르면 어떻게 되나?**
   프록시를 거치지 않아 표시가 무시된다. 다른 빈으로 나누거나 `TransactionTemplate`을 쓴다. 이 프로젝트의 결제 승인은 뒤의 방법이다.
2. **재고 확보에 `REQUIRED`가 아니라 `MANDATORY`를 쓴 까닭은?**
   트랜잭션 없이 불렀을 때 재고만 커밋되는 실수를 바로 오류로 드러내려고(IM-39 A).
3. **결제사 호출을 왜 트랜잭션 밖에 두나?**
   느린 바깥 호출 동안 연결과 잠금을 쥐지 않으려고. 그리고 부르기 전에 "요청했다"를 커밋해 두어야 서버가 꺼져도 나중에 맞출 수 있다.
4. **결제사 응답이 시간 초과면 실패로 처리해도 되나?**
   안 된다. 승인됐을 수 있다. 결과 불명으로 두고 조회와 통지로 맞춘다.
5. **`FOR UPDATE`로 잠갔는데도 옛 값을 읽을 수 있나?**
   REPEATABLE READ면 그렇다. 잠근 행은 최신이지만, 기다리기 전에 스냅샷이 잡혀 있으면 그 뒤의 보통 읽기는 옛 값이다.
6. **이 프로젝트에서 AOP를 어디에 썼나?**
   `@Transactional`의 프록시뿐이다. 직접 만든 `@Aspect`는 없다.
