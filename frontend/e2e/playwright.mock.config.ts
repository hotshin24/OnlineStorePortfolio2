import { defineConfig, devices } from "@playwright/test";

// 화면만 보는 시험 (L1): DB·Docker·실제 모델 없이 정해 둔 응답으로 권한·실패·시간 초과·중복·모바일·키보드를 본다.
// 여기서 통과해도 실제 연동이 된 것이 아니다. 실제 DB 시험은 tests/ (playwright.config.ts).
// 실행: npx playwright test -c playwright.mock.config.ts
// 여러 세션이 함께 돌릴 때는 자기 포트를 준다: MOCK_PORT_ADMIN(mock/lib.ts와 같은 이름), MOCK_PORT_SERVER
const MOCK = Number(process.env.MOCK_PORT_SERVER ?? 8199), CUSTOMER = Number(process.env.MOCK_CUSTOMER_PORT ?? 3199), ADMIN = Number(process.env.MOCK_PORT_ADMIN ?? 5198);
const out = process.env.E2E_OUTPUT_DIR ?? "/tmp/monowave-e2e-mock";
// 꺼 둔 3차 고객 화면의 시험 파일을 이름으로 고르면 그 화면의 스위치를 켜서 빌드한다 (29번). GitHub의 손 실행은 환경 변수를 따로 줄 수 없다
for (const [spec, flag] of [["inquiries", "MOCK_INQUIRY"], ["wishlist", "MOCK_WISHLIST"], ["unsubscribe", "MOCK_WISHLIST"], ["display", "MOCK_DISPLAY"], ["stories", "MOCK_STORIES"], ["recent", "MOCK_RECENT"], ["taste", "MOCK_TASTE"], ["guest", "MOCK_GUEST"], ["search", "MOCK_SEARCH"], ["homepage", "MOCK_HOME"]]) if (process.argv.some((v) => v === spec)) process.env[flag] ??= "on";
if (process.env.CI) process.env.SHOTS ??= `${out}/shots`; // 화면 사진은 결과 묶음에 함께 올라간다

export default defineConfig({
  testDir: "mock",
  outputDir: `${out}/mock-results`,
  fullyParallel: true,
  workers: 5,
  timeout: 45_000,
  expect: { timeout: 8_000 },
  reporter: [["list"]],
  use: { trace: "retain-on-failure", actionTimeout: 10_000, locale: "ko-KR", timezoneId: "Asia/Seoul" },
  projects: [["chromium", devices["Desktop Chrome"]], ["firefox", devices["Desktop Firefox"]], ["webkit", devices["Desktop Safari"]]].flatMap(([name, device]) =>
    [["pc", { width: 1280, height: 800 }], ["mobile", { width: 390, height: 844 }]].map(([v, viewport]) => ({ name: `${name}-${v}`, use: { ...(device as object), viewport: viewport as { width: number; height: number } } })),
  ),
  // 화면을 열지 않는 함수 시험(voice, ai-extras)만 돌릴 때: MOCK_NO_SERVER=1 (빌드와 서버를 건너뜀)
  webServer: process.env.MOCK_NO_SERVER ? undefined : [
    { command: `MOCK_PORT=${MOCK} node mock/server.mjs`, url: `http://127.0.0.1:${MOCK}/ready`, reuseExistingServer: false },
    // MOCK_ONLY=admin: 관리자 화면만 돌릴 때 고객 앱을 빌드하지 않는다
    ...(process.env.MOCK_ONLY === "admin" ? [] : [{
      // 앞 실행의 조회 결과(가짜 응답 포함)가 빌드 캐시에 남아 섞이지 않게 먼저 지운다
      command: `rm -rf ../customer/.next-e2e/cache/fetch-cache && npm --prefix ../customer run build && npm --prefix ../customer start -- -p ${CUSTOMER} -H 127.0.0.1`,
      url: `http://127.0.0.1:${CUSTOMER}`, timeout: 600_000, reuseExistingServer: false,
      env: { NEXT_PUBLIC_PREVIEW_NOTE: process.env.MOCK_PREVIEW_NOTE ?? "", NEXT_DIST_DIR: ".next-e2e", BACKEND_URL: `http://127.0.0.1:${MOCK}`, NEXT_PUBLIC_AI_ASSISTANT: "on", NEXT_PUBLIC_AI_VOICE: process.env.MOCK_VOICE ?? "on", NEXT_PUBLIC_AI_SIZE: process.env.MOCK_SIZE ?? "on", NEXT_PUBLIC_AI_STUDIO: process.env.MOCK_AI_STUDIO ?? "find=demo,size=demo,style=demo,photo=demo,voice=demo", SITE_URL: "https://shop.example", NEXT_PUBLIC_REVIEWS: process.env.MOCK_REVIEWS ?? "", NEXT_PUBLIC_COUPONS: process.env.MOCK_COUPONS ?? "", NEXT_PUBLIC_TRACKING: process.env.MOCK_TRACKING ?? "", NEXT_PUBLIC_PAYMENT_DISCOUNT: process.env.MOCK_PAYMENT_DISCOUNT ?? "", NEXT_PUBLIC_POINTS: process.env.MOCK_POINTS ?? "", NEXT_PUBLIC_MEMBER_CART: process.env.MOCK_CART ?? "", NEXT_PUBLIC_HOME_DISPLAY: process.env.MOCK_HOME ?? "", NEXT_PUBLIC_DISPLAY_MENU: process.env.MOCK_HOME ?? "", NEXT_PUBLIC_SEARCH: process.env.MOCK_SEARCH ?? "", NEXT_PUBLIC_INQUIRY: process.env.MOCK_INQUIRY ?? process.env.MOCK_GUEST ?? "", NEXT_PUBLIC_GUEST_INQUIRY: process.env.MOCK_GUEST ?? "", NEXT_PUBLIC_PRIVACY_REQUESTS: process.env.MOCK_GUEST ?? "", NEXT_PUBLIC_EXHIBITIONS: process.env.MOCK_DISPLAY ?? "", NEXT_PUBLIC_NOTICES: process.env.MOCK_DISPLAY ?? "", NEXT_PUBLIC_TASTE: process.env.MOCK_TASTE ?? "", NEXT_PUBLIC_TASTE_TERMS: process.env.MOCK_TASTE ? "2026-12-25" : "", NEXT_PUBLIC_RECENT: process.env.MOCK_RECENT ?? "", NEXT_PUBLIC_PAIRINGS: process.env.MOCK_RECENT ?? "", NEXT_PUBLIC_PRICE_DROP: process.env.MOCK_WISHLIST ?? "", NEXT_PUBLIC_STORIES: process.env.MOCK_STORIES ?? "", NEXT_PUBLIC_WISHLIST: process.env.MOCK_WISHLIST ?? "", NEXT_PUBLIC_PRODUCT_ALERTS: process.env.MOCK_WISHLIST ?? "" },
    }]),
    // MOCK_ONLY=customer: 고객 화면만 돌릴 때 관리자 앱을 띄우지 않는다 (다른 세션이 5198을 쓰는 동안에도 돌릴 수 있게)
    ...(process.env.MOCK_ONLY === "customer" ? [] : [{
      command: `cd ../admin && npx vite build --outDir dist-e2e --emptyOutDir && npx vite preview --outDir dist-e2e --port ${ADMIN} --strictPort --host 127.0.0.1`,
      url: `http://127.0.0.1:${ADMIN}`, timeout: 300_000, reuseExistingServer: false, env: { BACKEND_URL: `http://127.0.0.1:${MOCK}`, VITE_DESIGN_REVIEW: "on" },
    }]),
  ],
});
