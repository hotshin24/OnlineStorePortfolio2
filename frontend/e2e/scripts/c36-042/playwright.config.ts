import { defineConfig } from "@playwright/test";
import { sideOrigin } from "../../lib/sideLive";
import { need, required } from "../../lib/identityLive";
need(process.env.BACKEND_URL === "http://127.0.0.1:8402" && process.env.C36_TARGET_DB === "shop_try", "환경: 8402/shop_try 명시 필요");
required("PREP_TRANSPORT");
export default defineConfig({
  testDir: "../../tests/admin", testMatch: ["payment-environment-live.spec.ts", "warehouse-scope-live.spec.ts"],
  fullyParallel: false, workers: 1, retries: 0, timeout: 60_000,
  reporter: [["list"]], outputDir: "/tmp/c36-042-results",
  use: { baseURL: sideOrigin("C36_ADMIN_URL", "5402"), browserName: "chromium", trace: "off", screenshot: "off", video: "off", actionTimeout: 10_000, timezoneId: "Asia/Seoul" },
});
