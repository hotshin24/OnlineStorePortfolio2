"use client";

import { channelFromUserAgent } from "@/lib/channel";
import { call, type ReviewError } from "@/lib/reviews";
import { memberStore } from "@/lib/memberStore";

// 재입고·발매 알림 API (3차, 회원 C-402 A). 재입고는 사이즈(SKU)마다, 발매는 컬러마다 한 건.

export type AlertTarget = { type: "RESTOCK"; skuId: number } | { type: "LAUNCH"; styleColorId: number };
export type AlertSource = "PRODUCT_DETAIL" | "CART" | "WISHLIST";
export type AlertRow = {
  alertId: number;
  type: "RESTOCK" | "LAUNCH";
  status: string;
  requestedAt: string;
  sentAt: string | null;
  expiresAt: string | null;
  available: boolean;
  canRequestAgain: boolean;
  styleNo: string | null;
  styleNm: string;
  styleColorId: number;
  colorCd: string | null;
  colorDisplayNm: string;
  skuId: number | null;
  sizeCd: string | null;
  thumbnailUrl: string | null;
};
export type AlertPage = { items: AlertRow[]; nextCursor: string | null; totalCount?: number | null };

const ME = "/api/members/me/product-alerts";
const key = (t: AlertTarget) => (t.type === "RESTOCK" ? `s${t.skuId}` : `c${t.styleColorId}`);

/** 기다리는 신청: 대상 → 신청 번호 */
export const alertsOn = memberStore<ReadonlyMap<string, number>>(
  "alerts",
  async () => {
    const k = await call<{ restock: { skuId: number; alertId: number }[]; launch: { styleColorId: number; alertId: number }[] }>(`${ME}/keys`);
    return new Map([...k.restock.map((r) => [`s${r.skuId}`, r.alertId] as const), ...k.launch.map((r) => [`c${r.styleColorId}`, r.alertId] as const)]);
  },
  new Map(),
);
export const alertIdOf = (on: ReadonlyMap<string, number>, t: AlertTarget) => on.get(key(t));

export const getAlerts = (c: string | null): Promise<AlertPage> => call(ME + (c ? `?cursor=${encodeURIComponent(c)}` : ""));

/** 신청. 이미 있으면 그 신청을 돌려받는다. 끝나는 날은 재입고에만 뜻이 있다 */
export async function requestAlert(t: AlertTarget, source: AlertSource): Promise<{ alertId: number; expiresAt: string | null }> {
  const a = await call<{ alertId: number; expiresAt: string | null }>(ME, { method: "POST", body: JSON.stringify({ ...t, source }) });
  alertsOn.set(new Map(alertsOn.get()).set(key(t), a.alertId));
  alertsOn.saved();
  return a;
}

/** 취소. 이미 없어도 성공이다 */
export async function cancelAlert(alertId: number): Promise<void> {
  await call(`${ME}/${alertId}`, { method: "DELETE" });
  alertsOn.set(new Map([...alertsOn.get()].filter(([, id]) => id !== alertId)));
  alertsOn.saved();
}

/** 종류마다 보내기를 쉬는 설정 (IM-1578 A). 꺼도 신청은 남는다. 광고 수신 동의와 다른 것이다 */
export type AlertSettings = { restock: boolean; launch: boolean; rowVersion: number };
const SETTINGS = "/api/members/me/notification-settings";
export const getAlertSettings = (): Promise<AlertSettings> => call(SETTINGS);
export const putAlertSettings = (s: AlertSettings): Promise<AlertSettings> => call(SETTINGS, { method: "PUT", body: JSON.stringify(s) });
/** 한 종류를 켠다. 그사이 다른 기기에서 바뀌었으면(409) 다시 읽고 한 번 더. 다른 종류의 값은 건드리지 않는다 */
export async function turnOnKind(kind: "restock" | "launch", seen: AlertSettings): Promise<void> {
  try {
    await putAlertSettings({ ...seen, [kind]: true });
  } catch (e) {
    if ((e as ReviewError).status !== 409) throw e;
    const now = await getAlertSettings();
    if (!now[kind]) await putAlertSettings({ ...now, [kind]: true });
  }
}
export const settingOf = (t: "RESTOCK" | "LAUNCH") => (t === "RESTOCK" ? "restock" : "launch");

/** 알림을 신청할 수 있는 사이즈: 품절이고, 판매 전이거나 끝난 것이 아님 */
export const alertable = (k: { soldOut?: boolean; saleState?: string | null }) => !!k.soldOut && (k.saleState === "ON_SALE" || k.saleState === "SUSPENDED");

/** "품절이 아님" 답을 받았을 때 정말 살 수 있는지 다시 묻는다. 판매 전인 사이즈에도 같은 답이 오기 때문이다 */
export async function buyableNow(skuId: number): Promise<boolean> {
  try {
    const res = await fetch(`/api/products/skus?ids=${skuId}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
    return res.ok && !!((await res.json()) as { purchasable?: boolean }[])[0]?.purchasable;
  } catch {
    return false;
  }
}
export type AlertError = ReviewError;
