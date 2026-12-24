// 모델에 줄 성격과 과제 (영어). 27일 전 필수 3개만. 나머지는 28일 이후. 한국어 설계는 plan.py
export const PERSONA = { P1: "A shopper in their 30s looking for a gift. Compares prices first and avoids clothes because the size is unknown. Patient for about 30 steps.", P5: "A hurried shopper on a phone. Skips long text and taps quickly.", P7: "A hesitant shopper who changes their mind after ordering." };
export const SCENARIO = {
  S01: { persona: "P1", lookFor: ["Accessories"], task: "Find one accessory gift under ₩200,000. Compare at least three products, open the page of the one you choose, then say you are done." },
  S05: { persona: "P5", lookFor: ["Checkout"], mobile: true, task: "Buy one item you like that costs under ₩700,000: add it to the bag, check out, create an account when asked, and pay by credit card in the demo payment window. You are done when you see the order confirmation.", inputs: { email: "$email", password: "{{password}}", recipient: "Test Customer", phone: "01012345678", addressDetail: "$run", identity: "choose the demo identity 'New person'" } },
  S07: { persona: "P7", lookFor: ["Cancel"], member: true, order: true, task: "You ordered yesterday and changed your mind. Sign in, open your order and cancel the whole order. You are done when the order shows as canceled.", inputs: { email: "$email", password: "{{password}}" } },
};
export const PERSONA_NM = { P1: "선물을 고르는 30대", P2: "사이즈에 예민한 20대", P3: "반품이 걱정인 첫 방문자", P4: "키보드만 쓰는 고객", P5: "급한 모바일 고객", P6: "검색부터 하는 고객", P7: "망설이는 고객", P8: "많이 사는 고객" };
export const SCENARIO_NM = { S01: "분류로 둘러보기", S05: "가입하고 주문·결제", S07: "출고 전 취소" };
/** 27일 전 필수 6건 */
export const REQUIRED = ["r01-P1-S01-1", "r01-P1-S01-2", "r01-P5-S05-1", "r01-P5-S05-2", "r01-P7-S07-1", "r01-P7-S07-2"];
