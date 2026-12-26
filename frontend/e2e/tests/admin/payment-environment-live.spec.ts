import { test, expect, type Page } from "@playwright/test";
import { need } from "../../lib/identityLive";
import { bindSideAdmin, sideQuery } from "../../lib/sideLive";
test.use({ trace: "off", screenshot: "off", video: "off" });
test.beforeEach(async ({}, info) => need(info.config.configFile?.endsWith("scripts/c36-042/playwright.config.ts"), "환경: C36-042 전용 설정 필요"));
type Environment = { pg: string; providers: unknown[]; keys: { secretKeyConfigured: boolean; clientKeyConfigured: boolean; webhookSecurityKeyConfigured: boolean }; webhook: { limitPerMinute: number; rejectedLastHour: number | null; rejectedSinceStartup: number } };
function publicOnly(v: Environment) {
  const same = (v: object, names: string[]) => Object.keys(v).sort().join() === names.sort().join();
  need(same(v, ["pg", "providers", "keys", "webhook"]) && same(v.keys, ["secretKeyConfigured", "clientKeyConfigured", "webhookSecurityKeyConfigured"]) && same(v.webhook, ["limitPerMinute", "rejectedLastHour", "rejectedSinceStartup"]), "API: 공개 응답 계약 밖 필드 (값 비기록)");
  need(Object.values(v.keys).every(x => typeof x === "boolean"), "API: 키 원문 대신 설정 여부만 필요");
  need(["FAKE", "TOSS_TEST"].includes(v.pg) && Array.isArray(v.providers) && v.providers.length === 0, "API: 공개 환경·미제공 통계 계약 불일치");
  need(Number.isInteger(v.webhook.limitPerMinute) && v.webhook.limitPerMinute >= 3 && Number.isInteger(v.webhook.rejectedSinceStartup) && v.webhook.rejectedSinceStartup >= 0, "환경/API: 유효한 한도·거절 집계 필요");
}
async function screen(page: Page, v: Environment) {
  const dd = (label: string) => page.locator("dt").filter({ hasText: label }).locator("+ dd");
  for (const [label, k] of [["토스 서버 키 설정 여부", "secretKeyConfigured"], ["토스 클라이언트 키 설정 여부", "clientKeyConfigured"], ["웹훅 보안 키 설정 여부", "webhookSecurityKeyConfigured"]] as const)
    await expect(dd(label)).toHaveText(v.keys[k] ? "설정됨" : "설정되지 않음");
  await expect(dd("실행 서버 적용값 (주소당 1분)")).toHaveText(String(v.webhook.limitPerMinute));
  await expect(dd("서버를 켠 뒤 거절한 수")).toHaveText(String(v.webhook.rejectedSinceStartup));
  await expect(dd("최근 1시간 한도 초과 거절 수")).toHaveText(v.webhook.rejectedLastHour === null ? "집계하지 않음" : String(v.webhook.rejectedLastHour));
  need(!/(?:test|live)_(?:sk|ck)_|-----BEGIN .*PRIVATE KEY-----/.test(await page.locator("body").innerText()), "화면: 공개 가능한 값만 필요 (본문 비기록)");
}
test("F070 결제 환경: API와 화면 대조 → 모르는 PG 알림 400, 한도를 넘으면 429 → 거절 수 증가·재조회", async ({ page, request }) => {
  let stage = "환경 조회";
  try {
    await bindSideAdmin(page, "admin");
    const read = () => sideQuery<Environment>("admin", "/api/admin/payments/environment");
    const before = await read(); publicOnly(before);
    await page.goto("/payment-environment"); await screen(page, before);
    stage = "모르는 PG 알림과 한도 초과 거절";
    // 화면의 "거절한 수"는 1분 한도(1번 승인 300건)를 넘어 서버가 받지 않은 수다(WebhookRateLimitFilter). 한도 안의 모르는 PG 알림은 400(수신함에 남지 않음), 넘으면 429.
    let blocked = 0, invalid = 0;
    for (let i = 0; i < before.webhook.limitPerMinute + 400 && blocked < 3; i++) {
      const r = await request.post("http://127.0.0.1:8402/api/pg/webhooks/UNKNOWN_PG", {
        headers: { "tosspayments-webhook-signature": "invalid-c36-042", "tosspayments-webhook-transmission-time": new Date().toISOString() },
        data: { eventType: "PAYMENT_STATUS_CHANGED", data: {} },
      });
      if (r.status() === 429) blocked++;
      else { need(r.status() === 400 && (await r.json()).code === "PG_WEBHOOK_INVALID", "API: 한도 안의 모르는 PG 거절 필요"); invalid++; }
    }
    need(blocked === 3 && invalid > 0 && invalid <= before.webhook.limitPerMinute, "API: 한도를 넘은 요청부터 429 필요");
    stage = "거절 수 증가";
    const after = await read(); publicOnly(after);
    expect(after.keys).toEqual(before.keys); expect(after.webhook.limitPerMinute).toBe(before.webhook.limitPerMinute);
    stage = "화면 새로 조회·새로 고침";
    await page.getByRole("button", { name: "새로 조회", exact: true }).click(); await screen(page, after);
    await page.reload(); await screen(page, after);
    stage = "거절 수 증가";
    need(after.webhook.rejectedSinceStartup === before.webhook.rejectedSinceStartup + 3, "API: 거절 수가 보낸 3건만큼 늘어야 함");
  } catch { throw Error(`F070 실패: ${stage} (키·응답 본문 비기록)`); }
});
