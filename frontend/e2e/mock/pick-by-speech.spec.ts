import { expect, test } from "@playwright/test";
import { pickBySpeech, type Pick } from "../../admin/src/lib/pickBySpeech";

// 되물음의 목록에서 말로 고르기 (HACDS 되물음-1 A). 화면과 서버 없이 함수만
const LIST = [
  { no: "MW26FWJK103", name: "Curved Hem Cropped Biker Jacket", discountRt: 60 }, { no: "MW26FWKN103", name: "Wool Cable Jumper", discountRt: 50 },
  { no: "MW26FWCT101", name: "Wool Wrap Coat", discountRt: 25 }, { no: "MW26FWJK104", name: "Plaid Puffer Jacket", discountRt: 60 },
];
const at = (i: number): Pick => ({ kind: "picked", at: i });
const CASES: [string, Pick][] = [
  ["첫 번째", at(0)], ["첫번째요.", at(0)], ["두 번째 걸로", at(1)], ["두 번째 걸로 해 줘", at(1)], ["2번", at(1)], ["이번", at(1)], ["삼 번이요", at(2)], ["세번째 상품", at(2)], ["마지막 거", at(3)], ["네 번째로 할게요", at(3)],
  ["Biker Jacket", at(0)], ["wool coat", at(2)], ["Jumper로 할게", at(1)], ["MW26FWCT101", at(2)],
  ["50%", at(1)], ["오십 퍼센트 걸로", at(1)], ["25프로 상품", at(2)], ["이십오 퍼센트", at(2)], ["60% Puffer", at(3)],
  // 둘에 걸리면 정하지 않고 다시 묻는다
  ["60%", { kind: "many", at: [0, 3] }], ["Jacket", { kind: "many", at: [0, 3] }], ["wool", { kind: "many", at: [1, 2] }],
  // 목록에 없는 것은 만들지 않는다
  ["다섯 번째", { kind: "none" }], ["40%", { kind: "none" }], ["첫 번째 50%", { kind: "none" }],
  // 고치기
  ["아니 두 번째", at(1)], ["첫 번째 말고 두 번째", at(1)], ["취소", { kind: "clear" }], ["다시 고를게요", { kind: "clear" }],
  // 고르는 말이 아니다: 질문이나 승인
  ["60% 할인이 꼭 필요할까요?", null], ["첫 번째 상품의 재고가 몇 장이야?", null], ["승인해", null], ["첫 번째 승인해 줘", null], ["재고가 적은데", null], ["그럼 해 줘", null], ["", null], ["바이커 재킷", null],
];
for (const [text, want] of CASES) test(`"${text}"`, () => expect(pickBySpeech(text, LIST)).toEqual(want));
test("목록이 없으면 고르지 않는다", () => expect(pickBySpeech("첫 번째", [])).toBeNull());
