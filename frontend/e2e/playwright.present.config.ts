import { defineConfig } from "@playwright/test";
import base from "./playwright.config";

// 발표 예비 녹화와 사진 (docs/발표환경_점검표와_비상대응.md 4장). 시험이 아니라 시연 사이트를 실제 Chrome으로 따라 하며 찍는다.
// 실행은 scripts/present.sh. PRESENT_SERVE=1은 시험 서버에서 이 스크립트가 도는지 볼 때만 (GitHub)
const serve = process.env.PRESENT_SERVE === "1";

export default defineConfig({
  testDir: "present",
  outputDir: `${process.env.PRESENT_OUT ?? "test-results"}/.pw`,
  workers: 1,
  retries: 0,
  timeout: 900_000,
  expect: { timeout: 20_000 },
  reporter: [["list"]],
  use: { channel: "chrome", locale: "ko-KR", timezoneId: "Asia/Seoul", actionTimeout: 20_000, launchOptions: { slowMo: Number(process.env.PRESENT_SLOW ?? 350) } },
  ...(serve ? { webServer: base.webServer, globalSetup: base.globalSetup } : {}),
});
