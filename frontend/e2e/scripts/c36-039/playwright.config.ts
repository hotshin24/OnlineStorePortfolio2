import { defineConfig } from "@playwright/test";
import { required, need } from "../../lib/identityLive";

need(process.env.BACKEND_URL === "http://127.0.0.1:8402" && process.env.C36_TARGET_DB === "shop_try", "환경: 8402/shop_try 명시 필요");
const customer = new URL(required("C36_CUSTOMER_URL"));
need(customer.hostname === "127.0.0.1" && customer.protocol === "http:" && !customer.username && !customer.password && customer.pathname === "/" && !customer.search && !customer.hash, "환경: 옆자리 고객 앱 주소 필요");
need(!["3001", "3401"].includes(customer.port), "환경: 시연/검수 사이트 사용 금지");
required("C36_FAKE_LOG"); required("PREP_TRANSPORT");
export default defineConfig({
  testDir: "../../tests/customer", testMatch: "remaining-identity-live.spec.ts",
  fullyParallel: false, workers: 1, retries: 0, timeout: 60_000,
  expect: { timeout: 10_000 }, reporter: [["list"]],
  outputDir: "/tmp/c36-039-results",
  use: { baseURL: customer.origin, browserName: "chromium", trace: "off", screenshot: "off", video: "off",
    actionTimeout: 10_000, locale: "ko-KR", timezoneId: "Asia/Seoul" },
  // 서버 시작·전역 자료 변경·로그인 파일 읽기 없음. 실행 담당이 켜 둔 옆자리만 사용.
});
