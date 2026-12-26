import { adminCall } from "./api";

export type Reopening = {
  closingReopeningId: number; requestedByAdminUserId: number; rowVer: number;
  beforeClosingVersionNo: number; beforeClosingStatusCd: string;
  beforeAccountingPolicyVer: string | null; closingReopeningStatusCd: string; requestReasonCn: string;
};
const path = (ym: string) => `/api/admin/settlement-closings/${encodeURIComponent(ym)}/reopening`;
const post = (url: string, body: unknown) => adminCall(url, { method: "POST", body: JSON.stringify(body) });
export const fetchReopening = (ym: string) => adminCall<{ request: Reopening | null }>(path(ym));
export const requestReopening = (ym: string, body: { rowVer: number; reasonCn: string }) => post(path(ym), body);
export const approveReopening = (ym: string, id: number, rowVer: number) => post(`${path(ym)}/${id}/approve`, { rowVer });
export const decideReopening = (ym: string, id: number, decision: "withdraw" | "reject", body: { rowVer: number; reasonCn: string }) => post(`${path(ym)}/${id}/${decision}`, body);
