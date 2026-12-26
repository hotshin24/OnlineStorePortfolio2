import { test, expect } from "../../lib/adminFixtures";
import { H } from "../../lib/member";

type Run = { batchRunId: number; jobCd: string; executionTriggerCd: string; batchRunStatusCd: string; failureCnt: number; errorSummaryCn: string | null };
type Send = { NOTIFICATION_SEND_ID: number; SEND_KEY_VAL: string; NOTIFICATION_SEND_STATUS_CD: string; VENDOR_ACCEPTED_AT: string | null; BUSINESS_REF_ID: number };
type Wish = { wishlistItemId: number; styleColorId: number; savedPriceAmt: number; salePriceAmt: number; priceAlert: boolean };
type Wishes = { items: Wish[]; priceAlertSending: boolean };
const at = (ms: number) => new Date(Date.now() + 9 * 3600_000 + ms).toISOString().slice(0, 19);

// 근거: content.py 18-2·C-214·C-265·NT-19 — 동의한 찜의 인하 가격은 접수 기록으로 남고 같은 가격은 다시 알리지 않는다.
// 근거: prd_content.py PC-119 A·PC-120 A·PC-185 A — 컬러 특가가 끝나면 원래 가격으로 돌아간다.
// 실행 조건: 광고 발송이 승인된 가짜 발송 업체 전용 환경, KST 08~21시. 스위치·시계·실제 발송 업체는 이 시험이 바꾸지 않는다.
test("F077 가격 인하 → 수동 배치 → 발송 접수 재조회 → 같은 가격 중복 없음", async ({ admin, shop }, info) => {
  test.setTimeout(240_000);
  const auth = { ...H, Authorization: `Bearer ${shop.member.token}` };
  const read = async () => {
    const r = await shop.customer.get("/api/members/me/wishlist", { headers: auth });
    expect(r.ok()).toBe(true);
    return await r.json() as Wishes;
  };
  expect((await read()).priceAlertSending, "환경: 승인된 전용 환경의 가격 알림 발송 스위치 필요").toBe(true);
  const hour = Number(new Intl.DateTimeFormat("en-GB", { timeZone: "Asia/Seoul", hour: "2-digit", hourCycle: "h23" }).format(new Date()));
  expect(hour >= 8 && hour < 21, "환경: 알림시간 A에 따른 KST 08~21시 실행 필요").toBe(true);
  const run = async (job: string) => {
    const path = `/api/admin/batch-runs?jobCd=${job}&size=100`;
    const old = new Set((await admin.call<{ items: Run[] }>("GET", path)).items.map(r => r.batchRunId));
    await admin.call("POST", `/api/admin/batch-jobs/${job}/runs`, {});
    let found: Run | undefined;
    await expect.poll(async () => {
      found = (await admin.call<{ items: Run[] }>("GET", path)).items.find(r => !old.has(r.batchRunId) && r.executionTriggerCd === "MANUAL");
      return found?.batchRunStatusCd;
    }, { timeout: 60_000, message: `${job} 수동 실행이 성공해야 한다` }).toBe("SUCCEEDED");
    const saved = await admin.call<Run>("GET", `/api/admin/batch-runs/${found!.batchRunId}`);
    expect(saved).toMatchObject({ jobCd: job, batchRunStatusCd: "SUCCEEDED", failureCnt: 0 });
    info.annotations.push({ type: "batch-run", description: `${job}#${saved.batchRunId}` });
  };
  const list = await shop.customer.get("/api/products?size=40", { headers: H });
  expect(list.ok()).toBe(true);
  let chosen: { styleId: number; styleNo: string; colorId: number; price: number; lower: number } | undefined;
  for (const card of (await list.json()).items as { styleNo: string }[]) {
    const styles = await admin.call<{ items: { STYLE_ID: number; STYLE_NO: string; LIST_PRICE_AMT: number }[] }>("GET", `/api/admin/styles?keyword=${encodeURIComponent(card.styleNo)}`);
    const s = styles.items.find(x => x.STYLE_NO === card.styleNo);
    if (!s) continue;
    const limit = await admin.call<{ effectiveRt: number }>("GET", `/api/admin/styles/${s.STYLE_ID}/discount-limit`);
    const detail = await shop.customer.get(`/api/products/${card.styleNo}`, { headers: H });
    expect(detail.ok()).toBe(true);
    for (const c of (await detail.json()).colors as { styleColorId: number; salePriceAmt: number; skus: { purchasable: boolean }[] }[]) {
      const lower = Math.floor((Number(c.salePriceAmt) - 100) / 100) * 100;
      if (c.skus.some(k => k.purchasable) && lower > 0 && lower >= Number(s.LIST_PRICE_AMT) * (100 - limit.effectiveRt) / 100) {
        chosen = { styleId: s.STYLE_ID, styleNo: card.styleNo, colorId: c.styleColorId, price: Number(c.salePriceAmt), lower }; break;
      }
    }
    if (chosen) break;
  }
  expect(chosen, "자료: 할인 한도 안에서 100원 이상 내릴 수 있는 구매 가능 컬러 필요").toBeDefined();
  const c = chosen!;
  const wishPath = `/api/members/me/wishlist/${c.colorId}`;
  const sends = async () => (await admin.call<{ items: Send[]; totalCnt: number }>("GET",
    `/api/admin/notification-sends?memberNo=${encodeURIComponent(shop.member.memberNo)}&typeCd=MBR_WISH_PRICE_DROP&size=100`)).items;
  let requestNo: string | undefined, priceId: number | undefined;
  try {
    expect((await shop.customer.put(wishPath, { headers: auth, data: { source: "PRODUCT_DETAIL" } })).ok()).toBe(true);
    const consents = await shop.customer.get("/api/members/me/consents", { headers: auth });
    expect(consents.ok()).toBe(true);
    const email = (await consents.json()).items.find((x: { item: string }) => x.item === "ADVERTISING_EMAIL");
    expect(email).toBeDefined();
    expect((await shop.customer.put("/api/members/me/consents", { headers: auth,
      data: { items: [{ item: email.item, agreed: true, seenChangedAt: email.changedAt }] } })).ok()).toBe(true);
    expect((await shop.customer.put(`${wishPath}/price-alert`, { headers: auth })).status()).toBe(204);
    const wish = (await read()).items.find(w => w.styleColorId === c.colorId)!;
    expect(wish).toMatchObject({ priceAlert: true, savedPriceAmt: c.price });
    // 첫 성공 실행을 남겨 가격 변경 감시의 시작점을 마련한다. 같은 가격에서는 발송 행이 없어야 한다.
    await run("MBR_WISH_PRICE_DROP_SEND");
    expect(await sends()).toHaveLength(0);
    const start = at(5_000), end = at(180_000);
    const price = await admin.call<{ requestNo: string; priceHistIds: number[]; approvalRequired: boolean }>("POST", "/api/admin/price-change-requests", {
      title: `F077 ${shop.member.memberNo}`, desc: null, overlapChoices: {}, endChanges: [],
      lines: [{ priceRowTypeCd: "SALE_PRICE", styleId: c.styleId, styleColorId: c.colorId, skuId: null, amount: c.lower,
        applyStartAt: start, applyEndAt: end, priceChangeReasonCd: "MARKDOWN" }],
    });
    requestNo = price.requestNo; priceId = price.priceHistIds[0];
    expect(price.approvalRequired).toBe(false);
    await expect.poll(() => at(0) >= start, { timeout: 10_000 }).toBe(true);
    await run("PRD_PRICE_APPLY");
    expect((await read()).items.find(w => w.styleColorId === c.colorId)).toMatchObject({ salePriceAmt: c.lower, savedPriceAmt: c.price });
    await run("MBR_WISH_PRICE_DROP_SEND");
    await expect.poll(async () => (await sends()).length).toBe(1);
    expect((await sends())[0]).toMatchObject({ BUSINESS_REF_ID: wish.wishlistItemId });
    await run("SYS_NOTIFICATION_SEND");
    await expect.poll(async () => (await sends())[0]?.VENDOR_ACCEPTED_AT, { timeout: 30_000 }).toEqual(expect.any(String));
    const sent = (await sends())[0];
    expect(["ACCEPTED", "DELIVERED"]).toContain(sent.NOTIFICATION_SEND_STATUS_CD);
    const key = sent.SEND_KEY_VAL.split(":");
    expect(key.slice(0, 2)).toEqual(["MBR_WISH_PRICE_DROP", String(wish.wishlistItemId)]);
    expect(Number(key[2])).toBe(c.lower);
    const detail = await admin.call<{ send: Send; attempts: Send[] }>("GET", `/api/admin/notification-sends/${sent.NOTIFICATION_SEND_ID}`);
    expect(detail.send).toMatchObject({ SEND_KEY_VAL: sent.SEND_KEY_VAL, BUSINESS_REF_ID: wish.wishlistItemId });
    expect(detail.attempts).toHaveLength(1);
    expect(detail.attempts[0]).toMatchObject({ VENDOR_ACCEPTED_AT: sent.VENDOR_ACCEPTED_AT });
    await run("MBR_WISH_PRICE_DROP_SEND");
    await run("SYS_NOTIFICATION_SEND");
    expect((await sends()).map(s => s.NOTIFICATION_SEND_ID)).toEqual([sent.NOTIFICATION_SEND_ID]);
    const again = await admin.call<{ attempts: Send[] }>("GET", `/api/admin/notification-sends/${sent.NOTIFICATION_SEND_ID}`);
    expect(again.attempts).toHaveLength(1);
    expect(again.attempts[0]).toMatchObject({ VENDOR_ACCEPTED_AT: sent.VENDOR_ACCEPTED_AT });
  } finally {
    try {
      expect((await shop.customer.delete(`${wishPath}/price-alert`, { headers: auth })).ok()).toBe(true);
      expect((await read()).items.find(w => w.styleColorId === c.colorId)?.priceAlert).toBe(false);
    } finally {
      if (requestNo && priceId) {
        const state = await admin.call<{ rows: { priceHistId: number; appliedAt: string | null; endedAt: string | null; revokedAt: string | null }[] }>("GET", `/api/admin/price-change-requests/${requestNo}`);
        const row = state.rows.find(r => r.priceHistId === priceId);
        expect(row).toBeDefined();
        if (row!.appliedAt && !row!.endedAt) {
          const end = at(5_000);
          await admin.call("POST", "/api/admin/price-change-requests", { title: "F077 시험 특가 종료", desc: null, lines: [], overlapChoices: {},
            endChanges: [{ priceHistId: priceId, newApplyEndAt: end, reasonCd: "CORRECTION", reasonCn: "시험 전 가격 복원" }] });
          await expect.poll(() => at(0) >= end, { timeout: 10_000 }).toBe(true);
          await run("PRD_PRICE_APPLY");
        } else if (!row!.appliedAt && !row!.revokedAt) {
          await admin.call("POST", `/api/admin/price-change-requests/${requestNo}/withdraw`, { reasonCd: "INPUT_ERROR", reasonCn: "시험 예약 정리" });
        }
        expect((await read()).items.find(w => w.styleColorId === c.colorId)?.salePriceAmt).toBe(c.price);
      }
      expect((await shop.customer.delete(wishPath, { headers: auth })).ok()).toBe(true);
      expect((await read()).items).toHaveLength(0);
    }
  }
});
