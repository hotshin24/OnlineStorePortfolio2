import { defineConfig } from "@playwright/test";
import base from "./playwright.config";
// 발표의 대신할 녹화 (14번, 합치지 않음). 소리 없음, 1920×1080
const p = base.projects!.find((x) => x.name === "admin-chromium")!;
export default defineConfig({ ...base, testDir: "films", retries: 0, workers: 1, fullyParallel: false, timeout: 420_000, projects: [{ ...p, name: "films", testDir: "films" }] });
