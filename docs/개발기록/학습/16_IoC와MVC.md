# 16. IoC와 MVC (24번 세션, 2026-12-25)

코드 경로는 `backend/src/main/java/com/shop/`부터다. 숫자는 2026-12-25의 `main`(`f1cbb996`)에서 셌다. 시험은 다시 돌리지 않았다.

`02_Spring구조와트랜잭션.md`는 계층과 주입을 짧게 다룬다. 이 글은 두 가지를 더 깊이 본다. **객체를 누가 언제 만드나**(IoC)와 **주소 하나가 메서드 하나로 이어지는 길**(MVC)이다.

## 이 글에서 배우는 것

1. IoC, DI, 컨테이너, 빈이 서로 어떤 사이인가
2. 서버가 켜질 때 일어나는 일
3. 요청 하나가 필터, `DispatcherServlet`, 컨트롤러를 지나 JSON이 되는 순서
4. 화면을 그리지 않는 MVC: 지금의 "뷰"는 무엇인가
5. 기동 직후 딱 한 번 난 500 오류의 정체

## 1. 무엇이 문제였나

주문을 만드는 `OrderCreateService`는 다른 객체 11개가 있어야 일한다. 매퍼, 회원, 상품, 재고, 암호화, 해시, 정책값, 시계, 주소록, 트랜잭션 관리자, 배송 지역이다. 그 11개도 저마다 다른 객체를 필요로 한다. 손으로 만들면 이렇게 된다.

```java
// 설명용 예시. 이 프로젝트의 코드가 아니다
DataSource ds = new HikariDataSource(…);
OrderMapper m = …(ds);
StockMapper sm = …(ds);
StockCommitmentService stock = new StockCommitmentService(sm, new InventoryPolicy(…), Clock.systemDefaultZone());
OrderCreateService create = new OrderCreateService(m, …, stock, …);
```

만드는 순서를 사람이 맞춰야 하고, 생성자가 하나 바뀌면 만드는 곳을 모두 고친다. 재고 서비스를 두 번 만들면 설정이 다른 두 개가 생길 수도 있다.

웹 쪽에도 같은 문제가 있다. 주소가 400개쯤 되는데 "이 주소는 이 메서드"를 `if`로 적을 수는 없다.

## 2. 개념

### IoC와 DI

| 말 | 뜻 |
|---|---|
| **IoC (제어의 역전)** | 흐름을 우리가 아니라 틀(프레임워크)이 쥐는 것. 우리는 부품을 만들어 두고, 언제 만들고 부를지는 스프링이 정한다 |
| **DI (의존성 주입)** | IoC의 한 방법. 필요한 객체를 스스로 만들지 않고 밖에서 받는다 |
| **컨테이너** (`ApplicationContext`) | 객체를 만들고, 서로 넣어 주고, 들고 있는 스프링의 창고 |
| **빈** | 컨테이너가 만들어 들고 있는 객체. 기본은 종류마다 하나(싱글턴) |

도서관에서 책을 직접 찾는 대신 사서에게 "이런 책이 필요하다"고 적어 두면 가져다주는 것과 같다. 적어 두는 곳이 **생성자**다.

싱글턴이므로 빈에는 **요청마다 달라지는 값을 칸으로 두면 안 된다.** 주문 서비스 객체 하나를 모든 고객이 함께 쓴다. 회원 번호를 칸에 저장하면 다른 고객의 번호로 덮인다.

### MVC

| 글자 | 원래 뜻 | 이 프로젝트에서 |
|---|---|---|
| M 모델 | 일의 결과가 담긴 자료 | `OrderView` 같은 응답 객체 |
| V 뷰 | 모델을 보이는 화면 | 서버에는 없다. JSON으로 바꾸는 변환기가 그 자리에 있고, 화면은 Next.js와 React가 그린다 |
| C 컨트롤러 | 요청을 읽고 일을 시키는 곳 | `OrderController` 등 58개 |

교재의 MVC는 컨트롤러가 뷰 이름을 돌려주고 JSP가 HTML을 그린다. 이 프로젝트에는 JSP도 Thymeleaf도 없다. `@RestController`가 돌려준 객체를 곧장 응답 본문으로 쓴다.

`DispatcherServlet`은 모든 요청을 먼저 받는 문지기 하나다. 주소를 보고 알맞은 컨트롤러의 메서드를 찾아 부른다. 이런 모양을 프런트 컨트롤러라고 한다.

## 3. 이 프로젝트의 코드

### 3-1. 빈은 어디서 오나

| 만드는 법 | 수 | 예 |
|---|---:|---|
| `@Service` | 127 | `OrderCreateService` |
| `@Component` | 73 | `NamedLock`, `AuditInterceptor` |
| `@RestController` | 58 | `OrderController` |
| `@Configuration` 클래스 안의 `@Bean` | 9 | `PersistenceConfig.clock()` |
| MyBatis가 만드는 매퍼 | 68 | `OrderMapper` (구현 클래스가 코드에 없음) |

시작점은 한 줄이다. `@SpringBootApplication`이 붙은 `ShopApplication`의 패키지(`com.shop`) 아래를 훑어 위의 표시가 붙은 클래스를 찾는다.

우리가 고칠 수 없는 클래스는 `@Bean`으로 만든다. 자바의 `Clock`에는 `@Component`를 붙일 수 없다.

```java
// common/persistence/PersistenceConfig.java
@Configuration
public class PersistenceConfig {

    /** 시각은 이 Clock에서 얻는다(테스트에서 고정 시각으로 바꿀 수 있게). KST (MY-4 A). */
    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
```

### 3-2. 주입은 모두 생성자로

```java
// order/api/OrderController.java
private final OrderCreateService create;
private final OrderQueryService query;
…
public OrderController(OrderCreateService create, OrderQueryService query, PurchaseConfirmService confirm, OrderCancelService cancel) {
```

`@Autowired`를 붙인 곳은 0곳이다. 생성자가 하나면 스프링이 알아서 쓴다. 칸이 `final`이라 만들어진 뒤에 바뀌지 않고, 빠뜨리면 컴파일되지 않는다. 시험에서는 스프링 없이 `new`로 만들 수도 있다.

### 3-3. 켜질 때 막아야 할 것을 막기

빈을 만들기 전에 끼어드는 자리도 있다. `common/env/FakeVendorGuard`는 `BeanFactoryPostProcessor`라서 빈이 하나도 만들어지기 전에 설정을 본다.

```java
// common/env/FakeVendorGuard.java
@Override
public void postProcessBeanFactory(ConfigurableListableBeanFactory factory) {
    List<String> why = problems(env);
    if (!why.isEmpty()) throw new IllegalStateException("서버를 시작하지 않습니다 (환경 " + ShopEnvironment.of(env) + "): " + String.join(", ", why)
```

운영 서버인데 결제사가 가짜면 서버가 뜨지 않는다. 처음 주문이 들어온 뒤에 아는 것보다 낫다(STB-48).

켜지는 순서는 이렇다.

```
main()
 └ ① 설정 읽기          application.yml + 환경 변수
   ② 빈 후보 찾기        com.shop 아래의 @Service, @Component …
   ③ 빈 만들기 전 검사    FakeVendorGuard → 틀리면 여기서 끝
   ④ 빈 만들기           필요한 것부터 차례로. 서로 물고 물리면 오류
   ⑤ 빈을 감싸기          @Transactional이 붙은 것은 프록시로
   ⑥ 모두 만든 직후       HandlerParameterNames, 공통코드 읽기
   ⑦ 8089 포트 열기       이제 요청을 받음
```

### 3-4. 요청 하나가 지나는 길

`POST /api/members/orders`가 들어왔을 때다.

```
브라우저 → Next.js (/api/** 를 그대로 넘김) → 톰캣 스레드 하나가 맡음
│
├─[필터] RequestTraceFilter        요청 번호를 로그에
├─[필터] 스프링 시큐리티 체인          /api/members/** 용 체인을 고름
│    ├ BearerTokenAuthenticationFilter   JWT 서명, 만료 확인. 틀리면 401로 끝
│    ├ ActorFilter                       "지금 누구인지"를 스레드에 묶음
│    └ MemberGuardFilter                 탈퇴 신청 중인 회원이면 403으로 끝
│
└─ DispatcherServlet
     ├ HandlerMapping     POST + /api/members/orders → OrderController.create
     ├ HandlerInterceptor  (관리자 주소만) 권한 확인
     ├ 인자 만들기          @AuthenticationPrincipal Jwt      ← 시큐리티가 확인한 토큰
     │                    @RequestHeader SalesChannel       ← "PC" 글자를 enum으로
     │                    @Valid @RequestBody …             ← JSON을 레코드로, 값 검사. 틀리면 400
     ├ OrderController.create 호출
     ├ 돌려준 ResponseEntity<OrderView> → JSON 변환기 → 201
     └ 어디서든 예외가 나오면 → GlobalExceptionHandler → { "code": "OUT_OF_STOCK", … }
```

필터와 인터셉터가 다른 점이 여기서 보인다. 필터는 `DispatcherServlet` **밖**이라 어떤 메서드가 불릴지 모른다. 인터셉터는 **안**이라 안다. 그래서 `@AdminPermission(menu, action)`이라는 메서드의 표시를 읽어야 하는 권한 검사는 인터셉터에 있다.

```java
// admin/web/AdminPermissionInterceptor.java
public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
    if (!(handler instanceof HandlerMethod m)) return true;
    AdminPermission p = m.getMethodAnnotation(AdminPermission.class);
    if (p == null) return true;
```

마지막 줄은 조심할 곳이다. 표시가 없으면 통과한다. 로그인한 관리자인지는 필터가 이미 봤지만, 새 관리자 API에 표시를 빠뜨리면 권한 검사 없이 열린다.

### 3-5. 컨트롤러는 얇게

컨트롤러가 하는 일은 셋뿐이다: 값을 꺼내고, 서비스를 부르고, 상태 코드를 정한다. 금액 계산이 컨트롤러에 있으면 AI 도구나 배치가 같은 계산을 쓸 수 없다. 실제로 `ProductQueryService`는 상품 목록 API와 AI 상품 찾기가 함께 쓴다.

## 4. 다른 방법과 고른 까닭

| 자리 | 다른 방법 | 결정과 까닭 |
|---|---|---|
| 화면 | 서버가 HTML을 그림(JSP, Thymeleaf) | 고객은 Next.js, 관리자는 React로 정했다(IM-6 A). 그래서 서버는 JSON만 준다 |
| 모듈 나누기 | 도메인마다 따로 빌드되는 모듈 | 단일 모듈(IM-18 A). 기록된 이유: "주문·결제·배송·재고가 서로를 많이 참조해서 지금 모듈로 나누면 의존 정리부터 해야 합니다. IM-17 A로 패키지를 도메인별로 두면 나중에 필요할 때 모듈로 뗄 수 있습니다." |
| 주입 방법 | 칸에 `@Autowired` | 생성자로만 한다. 이것을 묻고 정한 기록은 자료 부족 |
| 서비스마다 인터페이스 | `OrderService` + `OrderServiceImpl` | 쓰지 않는다. 구현이 하나뿐인 서비스에는 얻는 것이 없다(`14_다형성.md` 5장). 정한 기록은 자료 부족 |
| WebFlux | 스레드를 적게 쓰는 비동기 방식 | 쓰지 않는다. 의존성이 `spring-boot-starter-webmvc`다. MyBatis와 JDBC가 기다리는(블로킹) 방식이라 맞지 않는다. 견준 기록은 자료 부족 |

## 5. 장점과 단점

- 장점: 시험에서 부품만 바꿀 수 있다. 시계, 결제사, 택배사를 바꿔 "10분 뒤"와 "응답 없음"을 만든다.
- 장점: 모든 API의 오류 모양이 한 곳에서 정해진다.
- 단점: 누가 무엇을 넣어 주는지 코드에 직접 보이지 않는다. 오류가 켜질 때 한꺼번에 나온다.
- 단점: 빈이 서로 물고 물리면 켜지지 않는다. 알림과 주문이 그런 사이라 `ObjectProvider`로 늦게 찾는다(`14` 3-3).

## 6. 틀렸던 것

**STB-40: 기동 직후 딱 한 번 난 500.** 관리자 출고 목록이 서버를 켠 직후 한 번 500을 냈고 바로 다시 부르니 200이었다. 오류 문구는 "인자 이름이 없다"였다.

원인은 우리 코드가 아니라 스프링 7.1.0이 인자 이름을 읽는 방식이었다. 이름은 첫 요청 때 읽어 저장한다. 같은 API의 첫 요청 두 건이 겹치면, 한 스레드가 이름을 채우고 도구를 치운 사이에 다른 스레드가 빈 값을 읽을 수 있다. DB 없이 300만 번 되풀이해 295번 재현했다(3번 세션 기록). 같은 500을 실제 서버에서 다시 일으킨 시험은 없다.

고친 방법은 켜지는 순서를 이용한 것이다. 빈을 모두 만든 직후, 포트를 열기 전에 이름을 다 읽어 둔다.

```java
// common/web/HandlerParameterNames.java
@Component
public class HandlerParameterNames implements SmartInitializingSingleton {
    …
    @Override
    public void afterSingletonsInstantiated() {
        ParameterNameDiscoverer names = new DefaultParameterNameDiscoverer();
        for (RequestMappingInfoHandlerMapping m : mappings)
            m.getHandlerMethods().values().forEach(h -> resolve(h, names));
    }
```

배울 점: "다시 하니 됐다"로 넘어가지 않은 것이 원인을 찾게 했다. 그리고 싱글턴을 여러 스레드가 함께 쓴다는 것은 스프링 자신에게도 해당한다.

**F-57.** 관리자 로그인 응답에 쿠키 하나가 빠졌다. 컨트롤러가 응답 머리글을 통째로 쓰면서 시큐리티 필터가 먼저 넣은 `Set-Cookie`를 덮었다. 필터와 컨트롤러가 **같은 응답 객체**를 차례로 만진다는 것을 놓친 결함이다.

## 7. 확인하는 법

| 시험 | 무엇을 보나 |
|---|---|
| `HandlerParameterNamesTest` "기동 때 읽어 두면 요청용 HandlerMethod 복사본도 이름을 이미 갖고 있어, 탐색기가 비어도 null이 나오지 않는다" | 6장. DB 없이 돈다 |
| `ErrorResponseTest` "없는 주소는 404" | `DispatcherServlet`의 마지막 갈래 |
| `AdminHttpTest` | 실제 포트로 필터부터 컨트롤러까지 |

결과: `HandlerParameterNamesTest`는 고친 커밋(`241c42fe`) 때 통과했다. 나머지는 12-19의 547개 통과 기록에 있다. 이 글에서 다시 돌리지 않았다.

주소가 어느 메서드로 이어지는지는 `docs/pdf/API/운영_API_목록.pdf`에 모아 두었다.

## 8. 교재와 잇기

| 교재 | 자리 | 이 글의 어디 |
|---|---|---|
| 『스프링의 정석 기초편』 3장 PDF | DI 흉내내기 1~8, 빈 10, ApplicationContext 11~17, **IoC와 DI 18**, `@Autowired` 19~24 | 2장, 3-1, 3-2 |
| 같은 책 2장 PDF | 관심사 분리와 MVC 패턴 41~46, Filter 70~72, `@RequestParam` 73~75, `@GetMapping` 86~90 | 2장, 3-4 |
| 같은 책 2장 PDF | 예외 처리 113~126, **DispatcherServlet 127~135**, 변환과 검증 136~147 | 3-4 |
| 『이펙티브 자바』 | "자원을 직접 명시하지 말고 의존 객체 주입을 사용하라" (스캔 앞권 28~30번째 쪽) | 1장, 3-2 |

교재와 다른 점 셋: 교재는 뷰(JSP)를 돌려주고 이 프로젝트는 JSON을 준다. 교재는 `@Autowired`를 칸에 붙이는 예가 많고 여기는 생성자만 쓴다. 교재의 `web.xml`과 `servlet-context.xml`은 없고 스프링 부트가 대신한다.

## 9. 한 장 요약

| 칸 | 내용 |
|---|---|
| 문제 | 수백 개 객체의 만드는 순서, 주소와 메서드 잇기 |
| 최초 설계 | 도메인 → 계층 패키지, 단일 모듈 (IM-17 A, IM-18 A) |
| 발견한 문제 | 첫 요청이 겹치면 500 (STB-40) |
| 대안 | 서버 화면, 모듈 분리, WebFlux |
| 선택 이유 | 4장 |
| 코드 | `ShopApplication`, `PersistenceConfig`, `SecurityConfig`, `AdminPermissionInterceptor`, `GlobalExceptionHandler`, `HandlerParameterNames` |
| DB 연결 | `DataSource`와 매퍼도 빈 (`17_JDBC.md`) |
| 흐름 | 3-3, 3-4 |
| 검증 | 7장 |
| 한계 | 권한 표시를 빠뜨린 관리자 API는 로그인만 확인됨 |
| 결정과 커밋 | IM-6, IM-17, IM-18, IM-19, `241c42fe` |
| 면접 한 문장 | "객체를 만들고 잇는 일은 컨테이너가, 주소를 메서드에 잇는 일은 DispatcherServlet이 합니다. 뷰는 서버에 없고 JSON을 돌려줍니다." |

## 10. 스스로 답해 보기

1. IoC와 DI의 차이는? → IoC는 흐름을 틀이 쥔다는 큰 생각이고, DI는 필요한 객체를 밖에서 넣어 주는 구체적인 방법이다. 스프링이 컨트롤러를 불러 주는 것도 IoC다.
2. `OrderCreateService`에 `private long memberId;`를 두면 무엇이 잘못되나? → 객체가 하나라 여러 고객이 함께 쓴다. 번호가 섞인다.
3. 권한 검사를 필터에 두지 않은 까닭은? → 필터는 어느 메서드가 불릴지 몰라 메서드에 붙은 표시를 읽을 수 없다.
4. 본문 JSON의 수량이 `"abc"`면 어디서 멈추나? → 인자를 만들다 멈춘다. 컨트롤러는 불리지 않고 400 `INVALID_REQUEST`가 나간다.
