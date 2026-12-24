# Java 문법과 읽는 법 (11번 세션, 2026-12-25)

이 프로젝트의 백엔드 코드를 **읽을 수 있게** 되는 것이 목표다. 문법을 처음부터 모두 다루지 않고, 실제 코드에 자주 나오는 여섯 가지(레코드, enum, Optional, 스트림, 예외, 제네릭)를 한 줄씩 푼다.

- 코드의 자리는 `backend/src/main/java/com/shop/` 아래다. 길면 `…`로 줄였다.
- "설명용 예시"라고 적은 것만 지어낸 코드다. 그 결과는 이 컴퓨터의 Java 25에서 돌려 확인했다.
- 백엔드는 Java 25, Spring Boot 4를 쓴다(IM-2 A).

**읽는 순서:** 0장으로 코드 한 줄을 읽는 법을 익히고, 1~6장을 차례로 본 뒤, 7장에서 실제 주문 코드를 처음부터 읽어 본다.

---

## 0. 먼저 알아 둘 말

```java
public Actor current() { … }
```

| 조각 | 뜻 |
|---|---|
| `public` | 어디서든 부를 수 있다. `private`이면 이 클래스 안에서만 |
| `Actor` | 돌려주는 값의 종류(타입). 돌려줄 것이 없으면 `void` |
| `current` | 메서드 이름 |
| `()` | 받는 값(매개변수) 자리. 비어 있으면 받지 않는다 |

| 말 | 뜻 |
|---|---|
| 클래스 | 값과 기능을 묶은 설계도. `new`로 만든 실물이 객체 |
| `static` | 객체를 만들지 않고 클래스 이름으로 바로 부른다. `Actor.member(1)` |
| `final` | 한 번 정하면 다시 넣을 수 없다 |
| `null` | 아무것도 가리키지 않음. 여기에 대고 기능을 부르면 `NullPointerException`(NPE) |
| `var` | 타입을 오른쪽을 보고 컴파일러가 정한다. `var ad = req.address();` |
| `조건 ? A : B` | 조건이 맞으면 A, 아니면 B |
| `@이름` | 붙임말(애너테이션). 스스로 하는 일은 없고, 스프링이나 검사 도구가 보고 움직인다 |

**`long`과 `Long`은 다르다.** `long`은 숫자 그 자체라 비울 수 없다. `Long`은 숫자를 담은 상자라 `null`이 될 수 있다. 이 프로젝트는 "값이 없을 수 있는 칸"에 `Long`을 쓴다.

---

## 1. 레코드: 값만 담는 묶음

### 무엇이 문제였나

고객이 주문하면 화면이 "코트 M 한 벌, 니트 L 두 벌, 받는 곳은 여기"를 보낸다. 서버는 이 값을 담을 그릇이 필요하다. 보통 클래스로 만들면 칸마다 읽는 메서드, 비교하는 메서드, 찍어 보는 메서드를 모두 손으로 써야 한다.

### 개념

레코드는 **값만 담는 클래스를 한 줄로** 만드는 문법이다. 칸을 적으면 만드는 법, 읽는 법, 비교, 글자로 바꾸기를 컴파일러가 만들어 준다. 한 번 만들면 칸을 바꿀 수 없다.

### 이 프로젝트의 코드

`order/service/OrderCreateRequest.java`의 주문 한 줄:

```java
public record Line(@NotNull Long skuId, @NotNull @Min(1) @Max(99) Integer qty) {
}
```

| 조각 | 뜻 |
|---|---|
| `record Line(…)` | 이름이 `Line`인 레코드. 괄호 안이 칸 |
| `Long skuId` | 상품 옵션 번호. 화면이 빠뜨릴 수 있어 비울 수 있는 `Long` |
| `@NotNull` | 비어 있으면 거절 |
| `@Min(1) @Max(99)` | 1보다 작거나 99보다 크면 거절 |
| `{ }` | 더할 기능이 없어 비어 있음 |

읽을 때는 칸 이름을 메서드처럼 부른다: `l.skuId()`, `l.qty()`. `getSkuId()`가 아니다.

**만들 때 검사하기.** `common/actor/Actor.java`는 "누가 했는가"를 담는다.

```java
public record Actor(ActorType type, String id) {

    public static final Actor SYSTEM = new Actor(ActorType.SYSTEM, "app");

    public Actor {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(id, "id");
        if (id.isBlank() || id.length() > 100) throw new IllegalArgumentException("행위자 식별자는 1~100자: " + id);
    }

    public static Actor member(long memberId) { return new Actor(ActorType.MEMBER, Long.toString(memberId)); }
    …
}
```

- `public Actor { … }`에 괄호가 없다. 레코드에만 있는 짧은 생성자로, **칸에 값을 넣기 직전에** 돈다. 여기를 지나지 못하면 객체가 만들어지지 않는다.
- `requireNonNull(type, "type")`은 비어 있으면 바로 오류를 낸다.
- 100자는 DB 칸 `CREATED_BY`의 길이와 같다. DB까지 가서 실패하지 않고 앞에서 막는다.
- `Actor.member(7)`처럼 이름 있는 메서드로 만들면 유형을 잘못 적을 일이 없다.

이 프로젝트에서 레코드를 만드는 파일은 약 220개다. 요청과 응답, 두 값을 함께 돌려줄 때(`record Result(String orderNo, boolean created)`), 설정값에 쓴다.

### 다른 방법과 고른 까닭

DB에 넣고 고치는 행(`OrderRow` 등)은 레코드가 아니라 보통 클래스다. 시스템 칸 6개를 물려받아야 하는데(`extends Audited`) 레코드는 다른 클래스를 물려받을 수 없고, 저장한 뒤 DB가 매긴 번호를 다시 넣어야 하는데 레코드는 값을 바꿀 수 없다. 이렇게 나누기로 정한 결정 기록은 찾지 못했다(자료 부족).

### 조심할 것

레코드의 칸은 못 바꾸지만 **칸이 가리키는 목록의 속은 바뀔 수 있다.**

```java
// 설명용 예시
var list = new ArrayList<>(List.of(1));
var bag = new Bag(list);      // record Bag(List<Integer> items) {}
list.add(2);
bag.items().size();           // 2. 밖에서 바꾼 것이 보인다
```

막으려면 만들 때 `List.copyOf(…)`로 베낀다. `BusinessException`이 `Map.copyOf(properties)`를 쓰는 것이 같은 까닭이다(5장).

---

## 2. enum: 정해 둔 값 가운데 하나

### 무엇이 문제였나

"누가 했는가"의 종류는 회원, 관리자, 시스템, 배치, 외부 업체, 비회원 여섯뿐이다. 글자로 다루면 `"MEMBER"`를 `"MEMBR"`로 잘못 적어도 실행해 보기 전에는 모른다.

### 개념

enum은 **가질 수 있는 값을 모두 적어 둔 타입**이다. 목록에 없는 값은 컴파일이 되지 않는다.

```java
public enum ActorType {
    MEMBER, ADMIN, SYSTEM, BATCH, EXTERNAL, GUEST
}
```

### 값마다 딸린 정보를 붙이기

`common/web/ErrorCode.java`에는 오류 코드 277개가 있고, 저마다 HTTP 상태를 들고 있다.

```java
public enum ErrorCode {
    ROW_VERSION_CONFLICT(HttpStatus.CONFLICT),          // 행 버전 충돌
    OUT_OF_STOCK(HttpStatus.CONFLICT),                  // 일반 주문 가능 수량 부족
    PRODUCT_NOT_FOUND(HttpStatus.NOT_FOUND),
    …;

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
```

- `OUT_OF_STOCK(HttpStatus.CONFLICT)`의 괄호는 아래 생성자 `ErrorCode(HttpStatus status)`에 넘기는 값이다.
- 값 목록이 끝나면 `;`을 찍고, 그 아래에 칸과 메서드를 적는다.
- 그래서 `ErrorCode.OUT_OF_STOCK.status()`는 409다. 코드와 상태가 한 줄에 있어 따로 놀 수 없다.

`common/time/BusinessCalendar.java`는 같은 방식으로 "무슨 날을 셀지"와 DB 칸 이름을 묶었다.

```java
public enum Kind {
    BUSINESS("BUSINESS_DAY_YN"), SHIPPING("SHIPMENT_WORK_YN"), PICKUP("COURIER_PICKUP_YN");
    …
}
```

부르는 쪽은 `calendar.plus(결제일, 3, Kind.BUSINESS)`라고 쓴다. "법정 영업일로 3일"이 그대로 읽힌다.

### 다른 방법

주문 상태 같은 업무 코드는 enum이 아니라 글자(`"PAID"`)로 다룬다. `OrderStatusSummary`(4장)가 그렇다. 대신 DB의 CHECK 제약이 목록에 없는 값을 막는다. 글자로 둔 까닭의 결정 기록은 찾지 못했다(자료 부족). 오타를 컴파일 때 잡지 못하고 저장할 때 잡는다는 약점이 있다.

---

## 3. Optional: "없을 수 있음"을 적어 두기

### 무엇이 문제였나

티셔츠 세 장을 주문했는데 상자가 둘로 나뉘어 왔다. 배송 완료로 볼 수 있는지 판정하면 답은 "됐다(근거는 이 상자)" 아니면 "아직 모자라다"다. "아직"일 때 `null`을 돌려주면, 부르는 쪽이 확인을 잊었을 때 NPE가 난다.

### 개념

`Optional<X>`는 **X가 들어 있거나 비어 있는 상자**다. 돌려주는 타입에 적혀 있어, 부르는 쪽이 비었을 때를 생각하게 된다.

### 이 프로젝트의 코드

`delivery/service/DeliveryJudge.java`:

```java
/** 필요 수량에 닿으면 판정 값, 못 닿으면 빈 값 */
Optional<DeliveryJudgment> judge(long orderItemId, int requiredQty, String triggerCd) {
    if (requiredQty < 1) return Optional.empty();
    …
    if (basis == null) return Optional.empty();
    return Optional.of(new DeliveryJudgment(…));
}
```

- `Optional.empty()`는 빈 상자, `Optional.of(값)`은 값이 든 상자다. `Optional.of(null)`은 NPE가 난다. 비어 있을 수 있는 값은 `Optional.ofNullable(값)`로 담는다.

꺼내는 방법은 셋을 가장 자주 쓴다.

| 쓰는 법 | 비어 있으면 | 이 프로젝트의 예 |
|---|---|---|
| `.orElse(0)` | 정해 둔 값을 씀 | 결제 시도 차수: `ps.stream().mapToInt(p -> p.paymentSn).max().orElse(0) + 1` (첫 시도면 0 + 1) |
| `.orElseThrow(() -> new …Exception(…))` | 정한 오류를 냄 | `PurchaseConfirmService`: 주문 상품이 없으면 `ORDER_NOT_FOUND` |
| `.orElseThrow()` | `NoSuchElementException` | "여기서는 없을 수 없다"고 볼 때 |

세 번째는 정말 없을 수 없는 자리에만 쓴다. 고객이 틀린 번호를 보낼 수 있는 자리라면 두 번째여야 한다. 아니면 고객은 까닭을 모르는 500 오류를 받는다.

### 모든 곳에 쓰지는 않는다

매퍼(DB 조회)는 행이 없으면 `null`을 돌려준다. 7장의 `if (existing != null)`이 그 확인이다. 값 하나를 찾는 자리마다 둘 가운데 무엇을 쓸지는 정해 둔 규칙이 없고 섞여 있다. 읽을 때는 돌려주는 타입을 먼저 본다.

---

## 4. 스트림: 목록을 한 줄로 다루기

### 개념

스트림은 목록의 원소를 **차례로 흘려보내며** 거르고, 바꾸고, 모으는 방법이다. 언제나 세 부분이다.

```java
req.items().stream()                       // ① 흘려보내기 시작
   .map(OrderCreateRequest.Line::skuId)    // ② 하나씩 바꾸기 (거르기, 줄 세우기도 여기)
   .toList();                              // ③ 모으기
```

주문 줄 목록에서 옵션 번호만 뽑아 새 목록을 만든다. `for`로 쓰면 이렇다.

```java
// 설명용 예시: 위와 같은 일
List<Long> skuIds = new ArrayList<>();
for (OrderCreateRequest.Line l : req.items()) skuIds.add(l.skuId());
```

### 화살표와 두 점

| 모양 | 이름 | 뜻 |
|---|---|---|
| `l -> l.skuId()` | 람다 | "l을 받아 l의 skuId를 돌려준다". 이름 없는 작은 메서드 |
| `Line::skuId` | 메서드 참조 | 위와 같은 뜻을 짧게 쓴 것 |
| `() -> 42` | 람다 | 받는 것 없이 42를 돌려준다 |
| `(a, b) -> a` | 람다 | 둘을 받아 앞의 것을 돌려준다 |

### 자주 나오는 것

| ② 가운데 | 뜻 | ③ 끝 | 뜻 |
|---|---|---|---|
| `filter(조건)` | 맞는 것만 남김 | `toList()` | 목록으로. **더하거나 뺄 수 없는** 목록 |
| `map(바꾸기)` | 하나를 다른 것으로 | `findFirst()` | 첫 번째. `Optional`로 나옴 |
| `mapToInt(…)` | 숫자로 | `allMatch(조건)` / `anyMatch(조건)` | 모두 맞나 / 하나라도 맞나 |
| `sorted(…)` | 줄 세우기 | `collect(Collectors.toMap(…))` | 짝(Map)으로 |

②만 적으면 **아무 일도 일어나지 않는다.** ③이 있어야 흐르기 시작한다.

### 이 프로젝트의 코드

`order/service/OrderStatusSummary.java`는 주문 상품들의 상태를 모아 주문 하나의 상태를 정한다.

```java
if (items.stream().allMatch("PAYMENT_PENDING"::equals)) return "PAYMENT_PENDING";   // 판정 1
…
List<String> open = items.stream().filter(s -> !TERMINAL.contains(s)).toList();
…
boolean before = open.stream().anyMatch(s -> PROGRESS.get(s) <= 2);
boolean after = open.stream().anyMatch(s -> PROGRESS.get(s) >= 3);
if (before && after) return "PARTIALLY_SHIPPED";                                    // 판정 4
```

- 첫 줄: 모두 결제 대기면 주문도 결제 대기다.
- `open`은 끝난 상태(만료, 취소, 반품, 구매 확정)를 뺀 나머지다. `!`는 "아니면".
- 진행 순서가 2 이하(아직 창고)인 것과 3 이상(떠난 것)이 함께 있으면 "부분 배송"이다.

**예:** 코트는 `SHIPPED`(3), 니트는 `SHIPMENT_REQUESTED`(2)면 부분 배송이다.

**짝으로 모으기.** `OrderCreateService`의 옵션 번호 → 수량:

```java
Map<Long, Integer> qtyBySku = req.items().stream()
        .collect(Collectors.toMap(OrderCreateRequest.Line::skuId, OrderCreateRequest.Line::qty, (a, b) -> a, LinkedHashMap::new));
```

`toMap`에 넘긴 네 가지는 차례로 **무엇을 열쇠로, 무엇을 값으로, 열쇠가 겹치면 어느 값을, 어떤 Map에**다. 셋째가 없는데 열쇠가 겹치면 `Duplicate key` 오류가 난다. 넷째 `LinkedHashMap`은 담은 순서를 지킨다. 그냥 두면 순서가 보장되지 않는다.

### 조심할 것

- 빈 목록에 `allMatch`를 부르면 **참**이다. "맞지 않는 것이 하나도 없으므로"다. 빈 주문을 "모두 결제 완료"로 읽지 않게, 위 코드는 `!open.isEmpty() &&`를 앞에 둔 줄이 있다.
- `DeliveryJudge`는 스트림 대신 `for`를 쓴다. 한 번 돌며 수량 다섯 가지를 함께 세기 때문이다. 스트림이 늘 나은 것은 아니다.

---

## 5. 예외: 정상으로 끝낼 수 없음을 알리기

### 무엇이 문제였나

마지막 한 벌을 두 사람이 주문했다. 늦은 사람의 주문은 재고 단계에서 실패한다. 이때 ① 앞에서 넣은 주문 행을 모두 되돌리고 ② 고객에게 "품절"이라고 알려야 한다.

### 개념

`throw`로 던지면 그 자리에서 멈추고, 부른 쪽으로 계속 올라가다 `catch`를 만나면 거기서 처리된다. 스프링은 트랜잭션 메서드 밖으로 `RuntimeException`이 나가면 **DB 변경을 되돌린다.** (트랜잭션은 `02_Spring구조와트랜잭션.md`)

| 종류 | 컴파일러가 처리하라고 강제하나 | 이 프로젝트 |
|---|---|---|
| `Exception`을 물려받은 것 (검사 예외) | 예. `throws`나 `catch`가 있어야 함 | 업무 오류에는 쓰지 않음 |
| `RuntimeException`을 물려받은 것 (실행 예외) | 아니요 | `BusinessException`, `PgDeclinedException` 등 |

### 이 프로젝트의 코드

`common/web/BusinessException.java`:

```java
public class BusinessException extends RuntimeException {

    private final ErrorCode code;
    private final java.util.Map<String, Object> properties;

    public BusinessException(ErrorCode code, String message) {
        this(code, message, java.util.Map.of());
    }

    public BusinessException(ErrorCode code, String message, java.util.Map<String, Object> properties) {
        super(message);
        this.code = code;
        this.properties = java.util.Map.copyOf(properties);
    }
    …
}
```

- `extends RuntimeException`: 실행 예외의 한 종류라는 뜻이다. 그래서 던지면 트랜잭션이 되돌려진다.
- 생성자가 둘이다. `this(…)`는 같은 클래스의 다른 생성자를, `super(…)`는 물려받은 클래스의 생성자를 부른다.
- 업무 오류마다 클래스를 만들지 않고 **예외 하나에 코드를 담았다.**

받는 곳은 한 군데다. `common/web/GlobalExceptionHandler.java`:

```java
@ExceptionHandler(BusinessException.class)
public ProblemDetail business(BusinessException e) {
    ProblemDetail p = problem(e.code(), e.getMessage());
    e.properties().forEach(p::setProperty);
    return p;
}
```

어느 서비스에서 던지든 여기로 와서 HTTP 응답이 된다. 컨트롤러마다 `try`를 쓰지 않는다.

### 예외의 종류로 뜻을 나누기

`payment/service/PaymentService.java`에서 결제사에 승인을 요청한 뒤:

```java
} catch (PgDeclinedException e) {
    out = new Outcome(null, e, null);
} catch (PgUnknownResultException e) {
    out = new Outcome(null, null, e);
} catch (RuntimeException e) {
    log.warn("PG 승인 호출 오류, 결과 불명으로 둠: payment={}", p0.paymentNo, e);
    out = new Outcome(null, null, new PgUnknownResultException(e.getClass().getSimpleName()));
}
```

- `catch`는 위에서부터 맞춰 본다. 좁은 것을 먼저, 넓은 `RuntimeException`을 마지막에 둔다. 거꾸로 쓰면 컴파일이 되지 않는다.
- **거절은 실패가 확실하고, 응답 없음은 결과를 모르는 것이다.** 모르는 오류를 "실패"로 적으면, 돈은 나갔는데 주문은 없는 일이 생긴다. 그래서 모르는 것은 모두 "결과 불명"으로 두고 나중에 결제사에 다시 묻는다.

### 끝나면 꼭 되돌리기

`common/actor/ActorContext.java`:

```java
public static <T> T callAs(Actor actor, Supplier<T> work) {
    try (Scope ignored = open(actor)) {
        return work.get();
    }
}
```

`try ( … )`의 괄호 안에서 연 것은 정상으로 끝나든 예외가 나든 **자동으로 닫힌다**(try-with-resources). 여기서 닫기는 "행위자를 이전 사람으로 되돌리기"다. 되돌리지 않으면 스레드를 다시 쓰는 서버에서 다음 요청이 앞사람 이름으로 저장될 수 있다.

---

## 6. 제네릭: 타입을 나중에 정하기

### 무엇이 문제였나

교착이 나면 트랜잭션을 처음부터 다시 돌려야 한다. 주문 생성은 `Result`를, 결제 반영은 다른 것을 돌려준다. 돌려주는 타입마다 같은 재시도 코드를 따로 만들 수는 없다.

### 개념

`List<Long>`의 `< >` 안이 타입을 채우는 자리다. **"무엇의 목록인지"를 쓰는 사람이 정한다.** 메서드도 그렇게 만들 수 있다.

### 이 프로젝트의 코드

`common/persistence/LockConflictRetry.java`:

```java
public static <T> T run(String what, Supplier<T> work) {
    if (TransactionSynchronizationManager.isActualTransactionActive()) return work.get();
    for (int attempt = 0; ; attempt++) {
        try {
            return work.get();
        } catch (RuntimeException e) {
            if (!isLockConflict(e) || attempt >= WAIT_MS.length) throw e;
            …
            Thread.sleep(WAIT_MS[attempt]);
            …
        }
    }
}
```

첫 줄을 조각내면:

| 조각 | 뜻 |
|---|---|
| `<T>` (맨 앞) | "이 메서드는 타입 하나를 T라고 부르겠다"는 선언 |
| `T` (그다음) | 돌려주는 타입. 부르는 쪽이 정한 바로 그것 |
| `Supplier<T> work` | 받는 것 없이 T 하나를 주는 일감. `() -> …`를 넘긴다. `work.get()`이 실행 |

나머지:

- 이미 트랜잭션 안이면 다시 돌리지 않는다. 되돌리기로 표시된 트랜잭션은 다시 쓸 수 없다.
- `for (int attempt = 0; ; attempt++)`의 가운데가 비어 있다. 끝나는 조건이 없다는 뜻이고, `return`이나 `throw`로 나간다.
- `WAIT_MS`는 `{50, 150}`이다. 처음 한 번에 더해 두 번까지 다시 한다.
- 교착이 아닌 오류는 바로 다시 던진다(`throw e`). 품절을 세 번 시도할 까닭이 없다.

**읽는 요령:** `<T> T`가 나오면 "넘긴 일감이 돌려주는 것을 그대로 돌려준다"로 읽으면 대개 맞다.

### 정해진 갈래만 허락하기 (sealed)

`ai/tool/AiSubject.java`는 AI를 쓰는 사람이 관리자와 회원 둘뿐임을 타입으로 적었다.

```java
public sealed interface AiSubject {
    Actor actor();
    record Admin(long adminUserId, long adminSessionId) implements AiSubject { … }
    record Member(long memberId, long deviceId) implements AiSubject { … }
}
```

- `interface`는 "이런 기능이 있어야 한다"는 약속이고 `implements`는 그 약속을 지킨다는 뜻이다.
- `sealed`는 구현을 정해 둔 것만으로 막는다. 여기서는 같은 파일의 둘뿐이다.

그래서 `ai/tool/AiSubjects.java`의 갈래에는 "그 밖의 경우"가 없다.

```java
return switch (subject) {
    case AiSubject.Admin a -> sessions.isAlive(a.adminUserId(), a.adminSessionId());
    case AiSubject.Member m -> members.isAlive(m.memberId(), m.deviceId(), LocalDateTime.now(clock));
};
```

나중에 셋째 종류를 더하면 이 자리가 **컴파일되지 않아** 빠뜨릴 수 없다. 권한을 확인하는 곳이라 특히 도움이 된다.

---

## 7. 이제 한 번에 읽기: 주문 만들기

`order/service/OrderCreateService.java`에서 가장 어려워 보이는 줄이다.

```java
return LockConflictRetry.run("주문 생성", () -> tx.execute(st -> ActorContext.callAs(Actor.member(memberId), () -> {
    …
})));
```

(실제 코드는 `LockConflictRetry` 앞에 패키지 이름이 길게 붙어 있다.) **바깥에서 안으로** 읽는다.

1. `LockConflictRetry.run("주문 생성", () -> …)`: 교착이 나면 안의 일을 처음부터 다시 한다 (6장).
2. `tx.execute(st -> …)`: 안의 일을 트랜잭션 하나로 묶는다. 예외가 나가면 모두 되돌린다.
3. `ActorContext.callAs(Actor.member(memberId), () -> …)`: 안에서 저장하는 행의 "만든 사람"을 이 회원으로 적는다 (1장, 5장).
4. 가장 안쪽 `{ … }`가 진짜 주문 만들기다.

순서가 중요하다. 재시도가 트랜잭션 **바깥**에 있어야 한다. 안에 있으면 이미 되돌리기로 정해진 트랜잭션에서 다시 하게 된다.

안쪽의 처음 부분:

```java
OrderMemberSnapshot m = members.lockForOrder(memberId, today);          // ① 회원 행을 잠금

byte[] contentHash = contentHash(req);                                  // ② 같은 요청인지
OrderKey existing = mapper.findByRequestKey(requestKey);
if (existing != null) {
    if (Objects.equals(existing.memberId, memberId) && Arrays.equals(existing.orderRequestContentHash, contentHash))
        return new Result(existing.orderNo, false);
    throw keyReused();
}
```

- `Objects.equals(a, b)`: 둘 가운데 하나가 `null`이어도 안전하게 비교한다.
- `Arrays.equals(a, b)`: 배열의 **속**을 비교한다. 배열에 `==`나 `.equals()`를 쓰면 같은 배열 객체인지만 본다.
- 같은 요청이 두 번 오면 새로 만들지 않고 앞의 주문번호를 돌려준다. `false`는 "새로 만들지 않음"이다.

---

## 8. 틀렸던 것

**F-16: 한 번 읽을 값을 세 번 읽음 (12-24).** 관제 화면에서 CPU가 실제로는 97%인데 거의 늘 0%로 보였다. 값 하나를 "비었나, 음수인가, 돌려줄 값인가" 보느라 세 번 이어 읽은 탓이다. 이 값은 "직전에 읽은 뒤부터의 비율"이라 바로 다시 읽으면 0이 된다. 지금 코드(`ops/SystemMonitor.java`)는 한 번만 읽어 이름을 붙여 두고 그것을 쓴다.

```java
double v = g == null ? Double.NaN : g.value();
return Double.isNaN(v) || v < 0 ? null : v;
```

배울 점: **메서드를 부르는 것은 변수를 읽는 것과 다르다.** 부를 때마다 일이 일어나고 답이 달라질 수 있다. 읽은 횟수를 세는 시험이 고치기 전에는 실패(6번 읽음)하고 고친 뒤 통과했다.

**F-06: 취소했는데 멈추지 않음 (12-24).** 자바의 `CompletableFuture`를 취소하면 **기다리는 쪽만** 끝나고, 이미 시작한 일은 계속 돈다. 그래서 취소한 AI 실행에 늦게 온 답이 성공으로 저장될 수 있었다. 저장하기 직전에 "아직 열려 있는 실행인가"를 다시 보게 고쳤다. 이름만 보고 뜻을 짐작하지 말고 문서를 확인해야 하는 예다.

---

## 9. 확인하는 법

| 무엇 | 시험 클래스 | DB(Docker) |
|---|---|---|
| 재시도 횟수, 트랜잭션 안에서는 다시 안 함 | `com.shop.common.LockConflictRetryTest` (4개) | 필요 없음 |
| 오류 코드가 응답이 되는 것 | `com.shop.common.ErrorResponseTest` | 필요함 |
| 주문 만들기, 같은 요청 두 번 | `com.shop.order.OrderCreateTest` | 필요함 |

돌리는 명령: `cd backend && ./gradlew test --tests 'com.shop.common.LockConflictRetryTest'`. 이 글을 쓰면서 위 시험을 새로 돌리지는 않았다.

작은 문법은 파일 하나로 바로 해 볼 수 있다. `T.java`에 아래를 적고 `java T.java`를 실행한다.

```java
// 설명용 예시
import java.util.*;
public class T {
    record Line(long skuId, int qty) {}
    public static void main(String[] args) {
        System.out.println(new Line(7, 2));                            // Line[skuId=7, qty=2]
        System.out.println(new Line(7, 2).equals(new Line(7, 2)));     // true
        Long x = 1000L, y = 1000L;
        System.out.println((x == y) + " " + x.equals(y));              // false true
        System.out.println(List.<String>of().stream().allMatch("PAID"::equals)); // true
    }
}
```

셋째 줄이 `false`인 까닭: `==`는 상자(`Long`)가 **같은 상자인지** 보고, `equals`는 **속의 값**을 본다. 작은 수(-128~127)는 자바가 상자를 미리 만들어 함께 쓰므로 `==`도 참이 되어 더 헷갈린다. 상자끼리는 언제나 `equals`로 비교한다.

---

## 10. 스스로 답해 보기

**1. 요청은 레코드로, DB 행은 보통 클래스로 만든 까닭은?**
요청은 받은 뒤 바뀌면 안 되고, 레코드는 비교와 읽기를 만들어 준다. DB 행은 시스템 칸을 물려받고 저장 뒤 번호를 채워야 해서 바꿀 수 없는 레코드가 맞지 않는다.

**2. 업무 오류를 검사 예외로 만들지 않은 까닭은?**
스프링은 기본으로 실행 예외가 나갈 때 트랜잭션을 되돌린다. 검사 예외는 따로 설정하지 않으면 되돌리지 않는다. 부르는 곳마다 `throws`를 적는 일도 없다.

**3. `Optional.orElseThrow()`를 고객이 보낸 번호에 쓰면 무엇이 문제인가?**
까닭을 알 수 없는 예외가 되어 500 오류로 나간다. 고객이 틀릴 수 있는 자리는 오류 코드를 담은 예외를 던져 404나 400이 되게 한다.

**4. 결제사 호출에서 모르는 오류를 "실패"로 적지 않는 까닭은?**
응답을 못 받았을 뿐 승인은 됐을 수 있다. 실패로 적으면 돈은 나가고 주문은 없는 상태가 된다. 결과 불명으로 두고 다시 물어 확정한다.

**5. `sealed`와 `switch`를 함께 쓰면 무엇이 좋은가?**
종류를 하나 더하면 처리하지 않은 곳이 컴파일되지 않는다. 사람이 기억해야 할 일을 컴파일러가 맡는다.

**6. 재시도를 트랜잭션 바깥에 둔 까닭은?**
교착이 난 트랜잭션은 이미 되돌려졌다. 같은 트랜잭션에서 이어 하면 다시 실패하거나 앞의 변경이 빠진다. 처음부터 새 트랜잭션으로 해야 한다.

---

## 11. 여기서 다루지 않은 것

- 스프링이 객체를 만들어 넣어 주는 방법, `@Transactional`: `02_Spring구조와트랜잭션.md`
- 잠금과 교착의 원리: `03_동시성과잠금.md`
- 스레드, 가상 스레드, `Semaphore`: `개념연결.tsv`의 Java 줄
