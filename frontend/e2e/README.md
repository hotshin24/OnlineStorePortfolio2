# 화면 테스트 (Playwright)

고객 앱·관리자 앱을 실제 브라우저로 돌리는 테스트다 (구현 결정 IM-840~IM-849).

- 테스트 DB: 새 MySQL 8.4 컨테이너 `shop-e2e`(포트 3317)에 Flyway → `demoSeed` → `demoOrders` → `demoProducts` (IM-841 A). 로컬 데모 DB(3306)는 건드리지 않는다.
- 백엔드 8189, 고객 앱 3189(운영 빌드를 `.next-e2e`에), 관리자 앱 5189(운영 빌드를 `dist-e2e`에 미리 보기). 로컬 개발 서버(8089·3001·5173)와 겹치지 않는다.
- 브라우저: Chromium·Firefox·WebKit 모두, 고객 앱은 PC 1280px와 모바일 390px (IM-843 B, IM-847 B).
- 데이터: 테스트마다 회원·주문을 API로 새로 만든다 (`lib/member.ts`, `lib/admin.ts`, IM-849 A). 데모 데이터는 읽기용.
- 외부: 카카오 우편번호 스크립트는 가짜로 바꾼다 (`lib/fixtures.ts`, IM-844 A). 본인인증·결제·2차 인증은 백엔드의 가짜 업체를 쓴다.
- CI: `.github/workflows/e2e.yml`이 푸시마다 전체를 돌린다 (IM-848 B).

## 실행

```bash
cd frontend/e2e
npm ci && npx playwright install chromium firefox webkit   # 처음 한 번
npm run e2e                     # DB·백엔드 준비 → 테스트 → 정리 (한 번에)

# 나눠서
npm run db:up                   # 테스트 DB·백엔드 준비 (약 1분), 띄워 둔 채로
. scripts/env.sh && npx playwright test --project=customer-pc-chromium   # 원하는 것만
npm run db:down                 # 정리
```

- 다른 계정이 같은 `backend` 폴더에서 Gradle을 돌리고 있으면 복사본 폴더를 준다: `E2E_BACKEND_DIR=<복사본>/backend npm run db:up`.
- 로컬 결과 폴더는 `$TMPDIR/monowave-e2e`다(작업 폴더가 exFAT라 한글 폴더 이름을 지우지 못함). 보고서: `npx playwright show-report $TMPDIR/monowave-e2e/report`.
- 관리자 2차 인증은 다시 보내기 60초 간격(SY-17 A)이라 전역 준비가 최고 관리자 세션을 `.auth/admin.json`에 저장해 두고, 살아 있으면 다시 쓴다.
- 테스트 DB는 알림 결과 조회 대기를 1분으로 바꾼다(계약 서면 교부를 기다리는 출고 테스트가 짧아지게).
- 회원 쿠키 Secure는 끈다(`SHOP_MEMBER_COOKIE_SECURE=false`): WebKit은 `http://127.0.0.1`의 Secure 쿠키를 받지 않는다.

## 테스트 묶음

| 폴더 | 범위 |
|---|---|
| `tests/customer` | 고객 앱 쪽 19개와 처리: 둘러보기(메인·목록·상세·카드 담기·정적 쪽·404), 인증(가입·로그인·팝업·계정 찾기·재설정), 장바구니·체크아웃(우편번호·데모 PG 결제·결제 취소 뒤 다시 결제), 내 계정(정보·닉네임·비밀번호·수신 동의·주문 목록·취소·구매 확정·탈퇴와 취소) |
| `tests/admin` | 2단계: 주문(목록·열람 사유·상세·보류·해제·배송지 변경·가림 해제·서면 다시 보내기·고객 철회 반품 확인·공급 기한), 출고(작업 5단계·배송 완료 입력·미수령 확정·출고 누락 재발송·되돌림·피킹 결품·송장 재발번·출발 전 취소 요청·철회·확정·목록 정체 조건), 결제(목록·상세·가림 해제·환불 요청·예외 처리함). 3~5단계는 뒤에 |

- 관리자 테스트는 `lib/adminFixtures.ts`를 쓴다: 저장한 최고 관리자 세션, 열람 사유(탭 저장소에 "주문·배송 처리"), 가짜 우편번호, 테스트마다 새 회원·주문(`shop`), 관리자 API(`admin`).
- 결제 예외 처리함 테스트는 데모 예외 3건을 브라우저마다 하나씩 처리한다(가짜 PG의 응답 없음은 백엔드 안에서만 준비할 수 있음). 처리한 예외는 남지 않으므로 재시도나 테스트 DB를 다시 만들지 않은 두 번째 실행에서는 건너뛴다.
- 반품 확인 창의 접수 일시는 분 단위라, 배송 완료와 같은 분이면 저장되지 않는다(배송 완료 일시 ≤ 접수 일시). 테스트는 다음 분까지 기다린다.
