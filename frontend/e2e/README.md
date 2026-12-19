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
| `tests/admin` | 관리자 앱 (2~5단계) |
