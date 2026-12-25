import { expect, type Locator } from "@playwright/test";

/** 검수한 사유 고르기 (IM-1425 A). 신청이 있으면 그 사유 그대로, 없으면 단순 변심. 저장하려면 꼭 골라야 한다 */
export async function keepReason(d: Locator): Promise<void> {
  const same = d.getByRole("radio", { name: "신청 사유 그대로" });
  if (await same.count()) return same.check();
  await d.getByRole("combobox", { name: "확정한 사유" }).click();
  await d.page().getByRole("option", { name: /^단순 변심/ }).click();
}

/** 반품 확인의 둘째 단계 (STB-42 A): 환불 예정액과 단추의 금액이 같은지 보고 저장한다 */
export async function saveReturn(d: Locator): Promise<string> {
  const amount = (await d.locator("dt", { hasText: "환불 예정액" }).locator("xpath=following-sibling::dd[1]").innerText()).trim();
  expect(amount).toMatch(/^[\d,]+원$/);
  await d.getByRole("button", { name: `${amount} 환불하고 저장`, exact: true }).click();
  return amount;
}
