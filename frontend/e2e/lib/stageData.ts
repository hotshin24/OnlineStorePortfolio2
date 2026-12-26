import { mdAdmin } from "./adminFixtures";
import { sql } from "./l2db";

// 시연 자료와 회의실의 가짜 답 (11번). 시험(stage-ai-l2)과 띄워 보기(show.sh)가 같이 쓴다
export const day = (n: number) => new Date(Date.now() + 9 * 3_600_000 - n * 86_400_000).toISOString().slice(0, 10);
export const answer = (text: string, o: object = {}) => ({ text, tables: [], links: [], checkPoints: [], drafts: [], sources: [], products: [], ...o });

/** 시연 자료: 최근 7일 판매 금액 10위 안이면서 재고가 적은 사이즈가 있는 상품에 한도를 넘는 할인 요청을 하나 만든다 */
/** @param more 다른 상품의 대기 요청을 하나 더: 어느 요청인지 되묻는 장면 (되물음-1 A) */
export const material = async (more = false) => {
  const from = day(7), to = day(1), low = Number(sql("SELECT ATTR1_VAL FROM SYS_CODE WHERE CODE_CD = 'LOW_REMAINING_DISPLAY_QTY'")[0]?.[0] ?? 5);
  const rows = sql(`SELECT t.STYLE_ID, t.STYLE_NO, t.LIST_PRICE_AMT, t.AMT, t.QTY, (SELECT COUNT(*) FROM (SELECT c.STYLE_ID, SUM(v.GENERAL_ORDERABLE_QTY) q FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN INV_STOCK v ON v.SKU_ID = k.SKU_ID GROUP BY k.SKU_ID, c.STYLE_ID HAVING q <= ${low}) x WHERE x.STYLE_ID = t.STYLE_ID)
    FROM (SELECT s.STYLE_ID, s.STYLE_NO, s.LIST_PRICE_AMT, SUM(d.ORDER_AMT) AMT, SUM(d.ORDER_QTY) QTY FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID
          WHERE d.SALES_DT BETWEEN '${from}' AND '${to}' GROUP BY s.STYLE_ID, s.STYLE_NO, s.LIST_PRICE_AMT ORDER BY AMT DESC LIMIT 10) t ORDER BY t.AMT DESC`);
  console.log(`FACT|최근 7일 판매 10위 (품번, 금액, 수량, 재고 ${low}장 이하 사이즈 수)|${rows.map((r) => `${r[1]} ${r[3]} ${r[4]} ${r[5]}`).join(" / ")}`);
  const pick = rows.find((r) => Number(r[5]) > 0) ?? rows[0];
  const md = await mdAdmin();
  const make = (pick: string[], pay: number) => md.call<{ requestNo: string; approvalRequired: boolean }>("POST", "/api/admin/price-change-requests", { title: `연말 특가 ${100 - pay * 100}% (시연용 데모 자료)`, desc: null, endChanges: [],
    lines: [{ priceRowTypeCd: "SALE_PRICE", styleId: Number(pick[0]), styleColorId: null, skuId: null, amount: Math.round((Number(pick[2]) * pay) / 1000) * 1000, applyStartAt: `${day(-10)}T00:00:00`, applyEndAt: `${day(-17)}T00:00:00`, priceChangeReasonCd: "MARKDOWN" }],
    overlapChoices: { [pick[0]]: "WITHDRAW_EXISTING" } });
  const other = rows.find((x) => x !== pick);
  if (more && other) console.log(`FACT|시연 자료 (다른 요청)|${other[1]} ${(await make(other, 0.45)).requestNo}`);
  const r = await make(pick, 0.4);
  await md.close();
  console.log(`FACT|시연 자료|${pick[1]} 요청 ${r.requestNo} 결재 필요 ${r.approvalRequired}`);
  return { styleNo: pick[1], requestNo: r.requestNo };
};

/** 네 에이전트가 같은 상품을 보는 회의. 답하는 시간을 다르게 해서 끝나는 때가 다르다. 값은 모두 도구가 읽은 DB의 값이다 */
export function crossScripts(styleNo: string) {
  const from = day(7), to = day(1), all = ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"];
  const rank = sql(`SELECT s.STYLE_NO FROM PRD_SKU_SALES_DAILY_STAT d JOIN PRD_STYLE s ON s.STYLE_ID = d.STYLE_ID WHERE d.SALES_DT BETWEEN '${from}' AND '${to}' GROUP BY s.STYLE_NO ORDER BY SUM(d.ORDER_AMT) DESC LIMIT 10`).map((r) => r[0]);
  const lines: object[] = [{ agent: "OPERATIONS_MEETING", contains: "[부분별 답]", delayMs: 2500, tools: [], reply: { order: all, conflicts: [] } },
      { agent: "OPERATIONS_MEETING", contains: "", delayMs: 1500, tools: [], reply: { scope: "UNKNOWN", parts: all.map((agent) => ({ agent, question: `${styleNo} 상품을 살펴 주세요.` })) } },
      { agent: "PRICE_REVIEW", delayMs: 4000, tools: [{ name: "price_requests", args: { approval: "PENDING" } }], reply: { picks: [{ item: "REQUEST_LIST", styleNo: null, ref: "r2" }], tables: [{ ref: "r2", columns: ["requestNo", "styleNo", "maxDiscountRt", "approvalStatus"], rows: [0, 1] }], links: [] } },
      { agent: "SALES_ANALYST", delayMs: 3000, tools: [{ name: "product_stat", args: { from, to, limit: 10 } }], reply: answer("최근 7일 상품 판매 순위입니다. 값은 표에 있습니다.", { tables: [{ ref: "r2", title: "", columns: ["rank", "styleNo", "soldQty", "salesAmt"], rows: rank.map((_, i) => i) }] }) },
      { agent: "OPERATIONS_ASSISTANT", delayMs: 2000, tools: [{ name: "stock_search", args: { styleNo } }], reply: answer("이 상품의 재고입니다. 값은 표에 있습니다.", { tables: [{ ref: "r2", title: "", columns: ["warehouse", "color", "size", "orderableQty"], rows: [0, 1, 2] }] }) },
      { agent: "DAILY_CHECK_EXPLAINER", delayMs: 1500, tools: [{ name: "batch_runs" }], reply: answer("밤사이 돈 매일 검증의 결과를 모았습니다.") }];
  return { rank, lines };
}

/** 판매 통계가 비어 있으면 집계를 한 번 돌린다. 시연 자료(material)는 최근 7일 판매 순위에서 상품을 고른다 */
export async function stats(admin: { call: (m: "POST", path: string, body: object) => Promise<unknown> }) {
  for (const [job, t] of [["SYS_STAT_DAILY_AGGREGATE", "SYS_STAT_DAILY_MEMBER"], ["PRD_SALES_AGGREGATE", "PRD_SKU_SALES_DAILY_STAT"]] as const) {
    if (sql(`SELECT COUNT(*) FROM ${t}`)[0][0] === "0") await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, {});
    for (let i = 0; i < 60 && sql(`SELECT COUNT(*) > 0 FROM ${t}`)[0][0] !== "1"; i++) await new Promise((r) => setTimeout(r, 1000));
  }
}
