import { defineConfig } from "@playwright/test";
import base from "./films.config";
// 상품 사진이 든 시연 사이트에서 order와 stats만 다시 찍기 (11번, 합치지 않음). 이미 떠 있는 자리에 붙고, 서버나 앱을 띄우지 않는다
export default defineConfig({ ...base, globalSetup: "./films/site.setup.ts", webServer: undefined, grep: /(order|stats):/ });
