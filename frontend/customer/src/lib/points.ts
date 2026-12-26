"use client";

import { memberCall } from "@/lib/order";

// 적립금·예치금 조회 (2차). 예치금은 20번 서버(s20-deposit-ledger 60aa8a05e)의 모양, 적립금은 28번 서버(s28-point-ledger 8fd140ce8)의 모양. 실제 서버와는 아직 연결해 보지 않았다.
// 잔액은 서버가 셈한 값만 보인다. 화면이 내역을 더해 만들지 않는다. 차감 내역, 관리자 이름, 조정 사유는 응답에 없어야 한다.

/** 둘은 서버가 따로다. 하나를 읽지 못하면 그쪽만 null */
export type Balance = {
  points: { balanceAmt: number; scheduledAmt: number; /** 30일 안에 끝나는 합계와 그중 가장 이른 날 */ expiringAmt: number; firstExpiresDt: string | null; hasHistory: boolean } | null;
  storeCredit: { balanceAmt: number; payoutableAmt?: number; hasHistory?: boolean } | null;
};
export type Entry = {
  ledgerId: number;
  typeCd: string;
  reasonCd: string | null;
  amt: number;
  /** 적립금만: SCHEDULED, CONFIRMED, CANCELED */
  statusCd: string | null;
  occurredAt: string;
  expiresDt: string | null;
  orderNo: string | null;
};
export type EntryPage = { items: Entry[]; nextCursor: string | null };
type Page<T> = { items: T[]; nextCursor: number | null };
const next = (p: { nextCursor: number | null }) => (p.nextCursor === null ? null : String(p.nextCursor));
export type Group = "ALL" | "EARNED" | "USED" | "EXPIRED";

const BASE = "/api/members/me/points";
const DEPOSIT = "/api/members/me/deposits";
export async function getBalance(): Promise<Balance> {
  const [points, storeCredit] = await Promise.all([memberCall<Balance["points"]>(BASE).catch(() => null), memberCall<Balance["storeCredit"]>(DEPOSIT).catch(() => null)]);
  return { points, storeCredit };
}
const more = (cursor: string | null) => (cursor ? `&cursor=${encodeURIComponent(cursor)}` : "");
type Point = { pointLedgerId: number; transactionTypeCd: string; accrualReasonCd: string | null; statusCd: string | null; amt: number; orderNo: string | null; expiresDt: string | null; createdAt: string };
export async function getPointHistory(group: Group, cursor: string | null): Promise<EntryPage> {
  const p = await memberCall<Page<Point>>(`${BASE}/history?size=10${group === "ALL" ? "" : `&group=${group}`}${more(cursor)}`);
  return {
    nextCursor: next(p),
    items: p.items.map((e) => ({ ledgerId: e.pointLedgerId, typeCd: e.transactionTypeCd, reasonCd: e.accrualReasonCd, amt: e.amt, statusCd: e.statusCd, occurredAt: e.createdAt, expiresDt: e.expiresDt, orderNo: e.orderNo })),
  };
}
type Deposit = { depositLedgerId: number; transactionTypeCd: string; creditReasonCd: string | null; amt: number; orderNo: string | null; createdAt: string };
/** 서버의 설명(description)은 한국어라 보이지 않고, 코드로 영문 이름을 붙인다 */
export async function getCreditHistory(cursor: string | null): Promise<EntryPage> {
  const p = await memberCall<Page<Deposit>>(`${DEPOSIT}/history?size=10${more(cursor)}`);
  return {
    nextCursor: next(p),
    items: p.items.map((d) => ({ ledgerId: d.depositLedgerId, typeCd: d.transactionTypeCd, reasonCd: d.creditReasonCd, amt: d.amt, statusCd: null, occurredAt: d.createdAt, expiresDt: null, orderNo: d.orderNo })),
  };
}

/** 잔액이나 내역이 하나라도 있는 회원. 읽지 못한 쪽이 있으면 숨기지 않는다 */
export const hasAny = (b: Balance) =>
  !b.points || !b.storeCredit || b.points.balanceAmt !== 0 || b.points.scheduledAmt !== 0 || b.points.hasHistory || b.storeCredit.balanceAmt !== 0 || !!b.storeCredit.hasHistory;

const EARNED: Record<string, string> = { PURCHASE: "Earned from an order", EVENT: "Event points", RESTORE: "Returned with a new expiry date", MEMBER_MERGE: "Moved from your other account" };
const POINT: Record<string, string> = {
  USE: "Used",
  USE_CANCEL: "Returned",
  EXPIRATION: "Expired",
  ACCRUAL_CANCEL: "Taken back (order returned or canceled)",
  ACCRUAL_CLAWBACK: "Taken back (order returned or canceled)",
  RESTORE_REISSUE: "Returned with a new expiry date",
  MOVE_IN: "Moved from your other account",
  MOVE_OUT: "Moved to your other account",
  ADJUSTMENT: "Adjusted by MONOWAVE",
};
export const pointText = (e: Entry) => (e.typeCd === "ACCRUAL" ? (EARNED[e.reasonCd ?? ""] ?? "From MONOWAVE") : (POINT[e.typeCd] ?? "Points updated"));

const CREDITED: Record<string, string> = {
  REFUND_CREDIT: "Refund to store credit",
  VIRTUAL_ACCOUNT_OVERPAYMENT: "Overpayment returned",
  DELAY_COMPENSATION: "Compensation for a late refund",
  MEMBER_MERGE: "Moved from your other account",
};
const CREDIT: Record<string, string> = {
  USE: "Used",
  USE_CANCEL: "Returned",
  PAYOUT: "Withdrawn",
  PAYOUT_CANCEL: "Withdrawal canceled",
  OVER_REFUND_RECOVERY: "Refund correction",
  MOVE_IN: "Moved from your other account",
  MOVE_OUT: "Moved to your other account",
  ADJUSTMENT: "Adjusted by MONOWAVE",
};
export const creditText = (e: Entry) => (e.typeCd === "CREDIT" ? (CREDITED[e.reasonCd ?? ""] ?? "From MONOWAVE") : (CREDIT[e.typeCd] ?? "Store credit updated"));
