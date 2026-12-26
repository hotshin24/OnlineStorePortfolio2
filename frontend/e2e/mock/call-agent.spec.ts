import { expect, test } from "@playwright/test";
import { AGENT_VOICE, calledAgent, HOST_VOICE, voiceOf } from "../../admin/src/lib/callAgent";

// 말로 에이전트 부르기. 화면을 열지 않는다
test("부른 말만 지정으로 본다", () => {
  for (const [t, want] of [
    ["재고 에이전트에게 물어볼게요. 이 상품이 몇 장 남았나요?", "OPERATIONS_ASSISTANT"], ["재고 에이전트에게 물어볼게요", "OPERATIONS_ASSISTANT"], ["재고가 적은데", null],
    ["재고 에이전트, 이 상품 다시 확인해 주세요.", "OPERATIONS_ASSISTANT"], ["재고 담당에게 이 상품의 수량을 물어봐 줘", "OPERATIONS_ASSISTANT"], ["재고·운영 에이전트가 확인해 줘", "OPERATIONS_ASSISTANT"], ["재고운영 에이전트 확인해 줘", "OPERATIONS_ASSISTANT"],
    ["가격 심사 에이전트 한도를 다시 봐 줘", "PRICE_REVIEW"], ["가격심사 에이전트는 어떻게 봤나요?", "PRICE_REVIEW"], ["가격 담당자에게 요청 내용을 확인해 줘", "PRICE_REVIEW"],
    ["매출 분석 에이전트에게 지난주 순위를 물어봐 줘", "SALES_ANALYST"], ["매출 분석한테 다시 확인해 줘", "SALES_ANALYST"], ["시스템 검증 에이전트, 실패한 것이 있나요?", "DAILY_CHECK_EXPLAINER"], ["검증 담당", "DAILY_CHECK_EXPLAINER"],
    // 이름이 낱말로 쓰인 문장
    ["재고가 이렇게 적은데, 지금 할인을 승인할 필요가 있을까요?", null], ["재고를 알려 주세요", null], ["재고 담당 범위가 어디까지인가요?", null], ["가격을 40%로 낮추면요?", null], ["가격 결재 전에 확인할 점을 알려 주세요", null],
    ["매출 분석을 다시 해 주세요", null], ["운영 총괄 에이전트, 정리해 주세요", null], ["이 상품은 재고 에이전트가 봤나요?", null], ["매일 검증에서 실패한 것이 있나요?", null], ["출고가 늦어진 주문은 몇 건인가요?", null], ["", null],
    // 둘을 함께 부르면 정하지 않는다
    ["재고 에이전트하고 가격 에이전트가 확인해 줘", null], ["재고 에이전트, 가격 에이전트, 다시 확인해 줘", null], ["승인해", null],
  ] as const) expect.soft(calledAgent(t), t).toBe(want);
});

test("목소리는 읽기 하나에 하나: 한 에이전트만 답했을 때만 그 목소리이고, 없는 컴퓨터에서는 높낮이로", () => {
  const mac = ["유나", "Eddy (한국어(대한민국))", "Flo (한국어(대한민국))", "Reed (한국어(대한민국))", "Sandy (한국어(대한민국))"];
  const all = Object.keys(AGENT_VOICE);
  expect(new Set(all.map((cd) => voiceOf([cd], mac).names[0])).size, "맥에서는 넷이 서로 다른 목소리").toBe(4);
  for (const cd of all) expect(voiceOf([cd], mac).tone).toBeUndefined();
  expect(new Set(all.map((cd) => voiceOf([cd], ["유나"]).tone?.pitch)).size, "목소리가 하나뿐이면 높낮이로").toBe(4);
  for (const l of [[], ["PRICE_REVIEW", "SALES_ANALYST"], all, ["OPERATIONS_MEETING"]]) expect(voiceOf(l, mac)).toEqual(HOST_VOICE);
});
