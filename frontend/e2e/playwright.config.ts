import { defineConfig, devices } from "@playwright/test";
import { readFileSync } from "node:fs";

// 고객·관리자 앱 화면 테스트 (구현 IM-840~IM-849).
// 테스트 DB·백엔드는 scripts/db.sh up이 띄우고(IM-841 A), 두 앱은 여기 webServer가 띄운다(IM-845 B).
// 브라우저 3개 모두에서 모든 테스트(IM-843 B·IM-847 B), 고객 앱은 PC 1280px와 모바일 390px 두 번(IM-843).
const port = (name: string, d: number) => Number(process.env[name] ?? d);
const backend = `http://127.0.0.1:${port("E2E_BACKEND_PORT", 8189)}`;
const customer = `http://127.0.0.1:${port("E2E_CUSTOMER_PORT", 3189)}`;
const admin = `http://127.0.0.1:${port("E2E_ADMIN_PORT", 5189)}`;

const BROWSERS = [
  ["chromium", devices["Desktop Chrome"]],
  ["firefox", devices["Desktop Firefox"]],
  ["webkit", devices["Desktop Safari"]],
] as const;

// 꺼 둔 3차 고객 화면의 시험 파일을 골라 돌리면 그 화면을 켜서 빌드한다 (29번). 전체를 돌릴 때는 꺼진 채라 건너뛴다
for (const [spec, flags] of [["inquiries", ["INQUIRY"]], ["wishlist", ["WISHLIST", "PRODUCT_ALERTS"]], ["display", ["EXHIBITIONS", "NOTICES"]]] as const)
  if (process.argv.some((v) => v.includes(`customer/${spec}.spec`))) for (const f of flags) process.env[`NEXT_PUBLIC_${f}`] ??= "on";

// 외부 사이트는 그 빌드에서 보관한 공개 플래그 JSON을 전달한다 (비밀 환경 파일을 읽지 않는다).
const buildFlags = process.env.E2E_ADMIN_BUILD_FLAGS_JSON
  ? JSON.parse(readFileSync(process.env.E2E_ADMIN_BUILD_FLAGS_JSON, "utf8")) as { VITE_DESIGN_REVIEW?: string }
  : { VITE_DESIGN_REVIEW: process.env.VITE_DESIGN_REVIEW ?? "off" };
if (!["on", "off"].includes(buildFlags.VITE_DESIGN_REVIEW ?? "")) throw new Error("관리자 빌드의 VITE_DESIGN_REVIEW 값이 필요합니다.");
process.env.E2E_ADMIN_DESIGN_REVIEW = buildFlags.VITE_DESIGN_REVIEW;

const PC = { width: 1280, height: 800 };
const MOBILE = { width: 390, height: 844 };

export default defineConfig({
  testDir: "tests",
  // 결과 폴더: 로컬은 외장 드라이브(exFAT)가 한글 폴더 이름을 다르게 정규화해 지우지 못하므로 env.sh가 임시 폴더를 준다
  outputDir: process.env.E2E_OUTPUT_DIR ? `${process.env.E2E_OUTPUT_DIR}/test-results` : "test-results",
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  workers: process.env.CI ? 2 : 3,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  reporter: [["list"], ["html", { open: "never", outputFolder: process.env.E2E_OUTPUT_DIR ? `${process.env.E2E_OUTPUT_DIR}/report` : "playwright-report" }], ...(process.env.CI ? [["json", { outputFile: "e2e-result.json" }] as const] : [])],
  use: { trace: "retain-on-failure", screenshot: "only-on-failure", actionTimeout: 15_000, locale: "ko-KR", timezoneId: "Asia/Seoul" },
  metadata: { backend },
  globalSetup: "./lib/global-setup.ts",
  projects: BROWSERS.flatMap(([name, device]) => [
    { name: `customer-pc-${name}`, testDir: "tests/customer", use: { ...device, viewport: PC, baseURL: customer } },
    { name: `customer-mobile-${name}`, testDir: "tests/customer", use: { ...device, viewport: MOBILE, baseURL: customer } },
    { name: `admin-${name}`, testDir: "tests/admin", use: { ...device, viewport: PC, baseURL: admin } },
  ]),
  webServer: [
    {
      // 고객 앱: 운영 빌드를 따로 폴더(.next-e2e)에 만들어 띄움 (같은 앱 폴더의 개발 서버와 겹치지 않게)
      // 앞 실행의 조회 결과(가짜 응답 포함)가 빌드 캐시에 남아 섞이지 않게 먼저 지운다
      command: `rm -rf ../customer/.next-e2e/cache/fetch-cache && npm --prefix ../customer run build && npm --prefix ../customer start -- -p ${port("E2E_CUSTOMER_PORT", 3189)} -H 127.0.0.1`,
      url: customer,
      timeout: 600_000,
      reuseExistingServer: !process.env.CI,
      env: { NEXT_DIST_DIR: ".next-e2e", BACKEND_URL: backend, SITE_ENV: "test", SITE_URL: customer },
    },
    {
      // 관리자 앱: 운영 빌드를 따로 폴더(dist-e2e)에 만들어 미리 보기로 띄움 (같은 폴더의 개발 서버와 겹치지 않게, 프록시는 server.proxy를 따름)
      command: `cd ../admin && npx vite build --outDir dist-e2e --emptyOutDir && npx vite preview --outDir dist-e2e --port ${port("E2E_ADMIN_PORT", 5189)} --strictPort --host 127.0.0.1`,
      url: admin,
      timeout: 300_000,
      reuseExistingServer: !process.env.CI,
      env: { BACKEND_URL: backend, VITE_DESIGN_REVIEW: process.env.E2E_ADMIN_DESIGN_REVIEW! },
    },
  ],
});
