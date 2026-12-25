import { expect, type Locator } from "@playwright/test";

/** 반품 확인의 둘째 단계 (STB-42 A): 환불 예정액과 단추의 금액이 같은지 보고 저장한다 */
export async function saveReturn(d: Locator): Promise<string> {
  const amount = (await d.locator("dt", { hasText: "환불 예정액" }).locator("xpath=following-sibling::dd[1]").innerText()).trim();
  expect(amount).toMatch(/^[\d,]+원$/);
  await d.getByRole("button", { name: `${amount} 환불하고 저장`, exact: true }).click();
  return amount;
}
