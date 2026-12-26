import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { expect, test } from "../../lib/adminFixtures";
import { ADMIN, CUSTOMER } from "../../lib/env";
import { startAgents } from "../../lib/l2agents";
import { sql } from "../../lib/l2db";
import { signedIn } from "../../lib/member";
import { crossScripts, material } from "../../lib/stageData";

// 브라우저에서 직접 보기 위한 준비 (scripts/show.sh ready). 시험이 아니다. 테스트 모델의 답을 대본에 남겨 두고, 볼 주소와 붙여 넣을 글을 적는다
if ((process.env.AI_L2 ?? "").includes("SHOW"))
  test("띄워 보기 준비", async ({ admin, browser }) => {
    test.setTimeout(240_000);
    for (const [job, t] of [["SYS_STAT_DAILY_AGGREGATE", "SYS_STAT_DAILY_MEMBER"], ["PRD_SALES_AGGREGATE", "PRD_SKU_SALES_DAILY_STAT"]] as const) {
      if (sql(`SELECT COUNT(*) FROM ${t}`)[0][0] === "0") await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, {});
      await expect.poll(() => sql(`SELECT COUNT(*) > 0 FROM ${t}`)[0][0], { timeout: 60_000 }).toBe("1");
    }
    await startAgents("PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER", "OPERATIONS_MEETING", "IMAGE_PRODUCT_FINDER");
    const { styleNo, requestNo } = await material();
    const photo = (contains: string, extra: object) => ({ agent: "IMAGE_PRODUCT_FINDER", contains, delayMs: 2500, tools: [{ name: "find_products", args: { categories: "BAG/SHOULDER", colors: "BLACK", ...extra } }], reply: {
      text: "Here are items that look close to your photo.", tables: [], links: [], checkPoints: [], drafts: [], sources: [],
      products: ["MW26FWSB105", "MW26FWSB104", "MW26FWSB103"].map((no) => ({ styleNo: no, why: "A black shoulder bag." })), imageFeatures: { type: "SHOULDER", color: "BLACK", fit: null, pattern: null } } });
    const file = process.env.SHOP_AI_FAKE_SCRIPT!;
    writeFileSync(file, JSON.stringify([photo("1,400,000", { priceBelow: 1400000 }), photo("", {}), ...crossScripts(styleNo).lines, ...JSON.parse(readFileSync(file, "utf8"))]));
    const state = resolve(__dirname, "../../.auth/show-customer.json"), cx = await browser.newContext({ baseURL: CUSTOMER }), p = await cx.newPage();
    await signedIn(p);
    await cx.storageState({ path: state });
    await cx.close();
    const text = [`회의실    ${ADMIN}/ai/meeting`, `  붙여 넣기: ${styleNo} 가격 요청을 결재하기 전에, 요청 내용과 이 상품의 재고, 최근 7일 판매 순위를 함께 정리해 주세요.`,
      `사진 검색 ${CUSTOMER}  오른쪽 위 Ask → Search with a photo`, "  붙여 넣기: But under ₩1,400,000.", `가격 요청 ${requestNo} (승인 단추는 누르지 않음)`].join("\n");
    const out = resolve(__dirname, "../../.logs/show.txt");
    mkdirSync(dirname(out), { recursive: true });
    writeFileSync(out, text + "\n");
    console.log(text);
  });
