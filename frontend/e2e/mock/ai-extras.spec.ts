import { expect, test } from "@playwright/test";
import { readChildren, readImageFeatures, readOutfit, readScenarios } from "../../admin/src/lib/aiExtras";

// 새 도우미의 답 칸 읽기 (docs/AI설계_답칸5개_2026-12-24.md). 함수만 본다. 화면은 태그 트리 확인 뒤
const item = (skuId: number, priceAmt: number) => ({ styleNo: "MW26FWKN117", styleNm: "V-Neck Jumper", colorCd: "BU", color: "Bubblegum", skuId, size: "M", priceAmt });
const outfit = { items: [item(1, 390000), item(2, 790000)], totalAmt: 1180000, budgetAmt: 1500000 };
const scenario = { styleNo: "MW26FWPT102", styleNm: "Drawstring Shorts", from: "2026-11-26", to: "2026-12-23", days: 28, baseQty: 28, baseSalesAmt: 1000000, stockQty: 130, discountRt: 20, qtyChangeRt: 30,
  projectedQty: 36.4, projectedSalesAmt: 1040000, discountCostAmt: 260000, salesDiffAmt: 40000, salesDiffRt: 4.0, stockOutDt: "2027-04-03" };
const child = { agentCd: "SALES_ANALYST", name: "매출 분석", status: "SUCCEEDED", question: "지난 7일", text: "글", tables: [], checkPoints: [], sources: [], failure: null, elapsedMs: 8200, inputTokens: 5100, outputTokens: 430, costUsd: 0.0007 };

test("사진 특징: 모르는 값은 그 값만 비우고, 모두 비면 칸이 없다", () => {
  expect(readImageFeatures({ type: "COAT", color: "BLACK", fit: null, pattern: "<b>" })).toEqual({ type: "COAT", color: "BLACK", fit: null, pattern: null });
  for (const bad of [null, undefined, [], "COAT", {}, { type: null }]) expect(readImageFeatures(bad)).toBeNull();
});

test("코디: 합계가 상품 값의 합과 다르거나 하나라도 읽지 못하면 전체를 보이지 않는다", () => {
  expect(readOutfit(outfit)).toEqual(outfit);
  expect(readOutfit({ ...outfit, budgetAmt: null })?.budgetAmt).toBeNull();
  for (const bad of [{ ...outfit, totalAmt: 1000 }, { ...outfit, totalAmt: "1180000" }, { ...outfit, items: [item(1, 1180000)] }, { ...outfit, items: [item(1, 390000), { ...item(2, 790000), size: "" }] },
    { ...outfit, items: [item(1, 390000), item(1, 790000)] }, { ...outfit, budgetAmt: "많이" }, { ...outfit, items: null }, null]) expect(readOutfit(bad), JSON.stringify(bad)).toBeNull();
});

test("시뮬레이션: 안 하나라도 읽지 못하면 비교하지 않고, 전체 대상의 빈 칸은 null", () => {
  expect(readScenarios([scenario])).toEqual([scenario]);
  expect(readScenarios([{ ...scenario, styleNo: null, styleNm: null, stockQty: null, stockOutDt: null }])![0].stockQty).toBeNull();
  for (const bad of [[], [scenario, { ...scenario, projectedSalesAmt: "1,040,000" }], [{ ...scenario, days: null }], [{ ...scenario, stockOutDt: "곧" }], [scenario, scenario, scenario, scenario], null]) expect(readScenarios(bad), JSON.stringify(bad)).toBeNull();
});

test("회의실: 권한이 없어 받지 못한 비용은 0이 아니라 null이고, 모르는 상태가 있으면 전체를 보이지 않는다", () => {
  expect(readChildren([child])![0]).toMatchObject({ status: "SUCCEEDED", costUsd: 0.0007, answer: { text: "글" } });
  expect(readChildren([{ ...child, status: "NOT_PERMITTED", inputTokens: null, outputTokens: null, costUsd: null, elapsedMs: null, text: null }])![0]).toMatchObject({ costUsd: null, inputTokens: null, elapsedMs: null });
  expect(readChildren([])).toEqual([]);
  for (const bad of [[child, { ...child, status: "DONE" }], [{ ...child, name: "" }], null, {}]) expect(readChildren(bad), JSON.stringify(bad)).toBeNull();
});
