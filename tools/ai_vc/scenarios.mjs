// 모델에 줄 성격과 과제 (영어). 27일 전 필수 3개만. 나머지는 28일 이후. 한국어 설계는 plan.py
const BUY = { email: "$email", password: "{{password}}", recipient: "Test Customer", phone: "01012345678", addressDetail: "$run", identity: "choose the demo identity 'New person'" };
const PAY = "add it to the bag, check out, create an account when asked, and pay by credit card in the demo payment window. You are done when you see the order confirmation.";
export const PERSONA = { P1: "A shopper in their 30s looking for a gift. Compares prices first and avoids clothes because the size is unknown. Patient for about 30 steps.", P5: "A hurried shopper on a phone. Skips long text and taps quickly.", P4: "A shopper who uses only the keyboard, never a mouse. Stops when the focus is not visible.", P7: "A hesitant shopper who changes their mind after ordering." };
export const SCENARIO = {
  S01: { persona: "P1", lookFor: ["Accessories"], task: "Find one accessory gift under ₩200,000. Compare at least three products, open the page of the one you choose, then say you are done." },
  S05: { persona: "P5", lookFor: ["Checkout"], mobile: true, task: "Buy one item you like that costs under ₩700,000: add it to the bag, check out, create an account when asked, and pay by credit card in the demo payment window. You are done when you see the order confirmation.", inputs: { email: "$email", password: "{{password}}", recipient: "Test Customer", phone: "01012345678", addressDetail: "$run", identity: "choose the demo identity 'New person'" } },
  // 자율 쇼핑 대회 (S05와 함께 4명). 도착점은 모두 "직접 가입해 결제 완료 주문 1건"이고 조건만 다르다
  S06: { persona: "P7", lookFor: ["Checkout"], task: `Buy one item under ₩1,000,000. Before paying, change your mind once: when the demo payment window opens, press Cancel, then start the payment again and finish it. To begin, ${PAY}`, inputs: BUY },
  S13: { persona: "P1", lookFor: ["Accessories"], task: `Buy one accessory as a gift under ₩200,000. Compare a few first. Then ${PAY}`, inputs: BUY },
  S14: { persona: "P4", keyboard: true, lookFor: ["Checkout"], task: `Using only the keyboard, buy one item you like under ₩300,000: ${PAY}`, inputs: BUY },
  S07: { persona: "P7", lookFor: ["Cancel"], member: true, order: true, task: "You ordered yesterday and changed your mind. Sign in, open your order and cancel the whole order. You are done when the order shows as canceled.", inputs: { email: "$email", password: "{{password}}" } },
};
export const PERSONA_NM = { P1: "선물을 고르는 30대", P2: "사이즈에 예민한 20대", P3: "반품이 걱정인 첫 방문자", P4: "키보드만 쓰는 고객", P5: "급한 모바일 고객", P6: "검색부터 하는 고객", P7: "망설이는 고객", P8: "많이 사는 고객" };
export const SCENARIO_NM = { S01: "분류로 둘러보기", S05: "가입하고 주문·결제", S06: "결제를 한 번 취소했다가 다시", S13: "20만 원 안의 선물 사기", S14: "키보드만으로 주문·결제", S07: "출고 전 취소" };
/** 대회: 고객마다 [성격, 시나리오]. 시험 번호는 r<회차>-<성격>-<시나리오>-1 */
export const CONTEST = [["P1", "S13"], ["P4", "S14"], ["P5", "S05"], ["P7", "S06"]];
/** 27일 전 필수 6건 */
export const REQUIRED = ["r01-P1-S01-1", "r01-P1-S01-2", "r01-P5-S05-1", "r01-P5-S05-2", "r01-P7-S07-1", "r01-P7-S07-2"];
