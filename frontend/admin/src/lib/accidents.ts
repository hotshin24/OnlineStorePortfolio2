import { adminCall, adminDownload } from "./api";
import type { Row } from "./orders";
import { useSafeAction } from "./useSafeAction";

// 배송 사고 관리자 API (13번, 계약 docs/db/2차구현/API계약_배송회수.md 5장, 16번).
// 목록의 줄과 이력은 DB 칸 이름 대문자, 상세의 나머지와 요청 본문은 camelCase. 기한·한도·할 수 있는 처리는 서버 값만 쓴다.

export type AccidentKind = "shipment" | "pickup";
export const isKind = (v: string | undefined): v is AccidentKind => v === "shipment" || v === "pickup";

export type Accident = {
  accidentId: number; waybillId: number; accidentTypeCd: string; accidentStatusCd: string; statusChangedAt: string; detectionMethodCd: string; detectedAt: string; rowVer: number;
  accidentCn?: string | null; courierCaseNo?: string | null; courierCaseAcceptedAt?: string | null; responsibleAdminUserId?: number | null; responsibleAdminNm?: string | null; nextFollowupAt?: string | null;
  courierNoticeDeadlineDt?: string | null; courierNotifiedAt?: string | null; deadlineBaseDt?: string | null; liabilityExpiryDt?: string | null;
  compensationClaimAmt?: number | null; compensationClaimedAt?: string | null; proofSubmittedAt?: string | null; compensationDueDt?: string | null;
  supplementRequestedAt?: string | null; supplementDueDt?: string | null; supplementSubmittedAt?: string | null;
  compensationDecidedAt?: string | null; compensationDecisionCd?: string | null; compensationApprovedAmt?: number | null; compensationRejectionReasonCn?: string | null; objectionAt?: string | null;
  expectedCompensationMethodCd?: string | null; compensationReceivedAmt?: number | null; compensationReceivedAt?: string | null; accidentCloseReasonCd?: string | null;
};
export type AccidentBox = { waybillId: number; trackingNo?: string | null; statusCd: string; warehouseId: number; expectedDeliveryDt?: string | null; deliveredAt?: string | null; declaredValueAmt?: number | null };
export type AccidentLine = {
  requestItemId: number; targetTypeCd?: string | null; orderNo?: string | null; itemNm?: string | null; colorNm?: string | null; sizeNm?: string | null;
  qty: number; lostQty: number; damagedQty: number; lossAccidentId?: number | null; damageAccidentId?: number | null;
};
/** 값이 null이면 지금 할 수 있고 글이면 막힌 까닭. 칸이 없으면 모르는 처리라 단추를 두지 않는다 */
export type AccidentActions = Record<string, string | null>;
export type AccidentDetail = { accident: Accident; box: AccidentBox; lines: AccidentLine[]; pastAccidents: Accident[]; history: Row[]; remainingLimitAmt: number; actions: AccidentActions; closeReasons: string[]; pickupRequestIds?: number[];
  approvals?: Approvals };
/** 승인이 드는지와 기다리는 요청 (DC-281 A). claim이면 청구에, close면 끝내기에 승인이 든다. repaidAmt는 이미 돌려주기로 승인한 합. stale이면 이미 사고가 바뀌어 승인할 수 없는 요청이다 */
export type Approvals = { claimMaxAmt: number; claim: boolean; close: boolean; repaidAmt?: number; pending?: PendingApproval | null };
export type PendingApproval = { approvalRequestId: number; typeCd: string; agreedAmt: number; requestedByNm?: string | null; requestedAt: string; stale: boolean };
export type AccidentBoxView = { box: AccidentBox; lines: AccidentLine[]; accidents: Accident[] };
export type AccidentPage = { page: number; size: number; totalCnt: number; items: Row[] };
export type Done = { accidentId: number; statusCd: string; rowVersion: number };
export type RegisterInput = {
  waybillId: number; type: string; detection: string; detectedAt: string; description: string | null; responsibleAdminId: number | null; nextFollowupAt: string | null; recoveredDt: string | null; pastChecked: boolean;
};

/** 목록 검색 조건 (주소 ?… 와 같은 이름). kind는 경로로 간다 */
export const ACCIDENT_KEYS = ["kind", "status", "type", "responsibleAdminId", "trackingNo", "caseNo", "followupDue", "noticeSoon", "page", "size"] as const;
/** "통지 기한이 가까운 것만"이 보는 날수 */
export const NOTICE_SOON_DAYS = 3;

const url = (kind: AccidentKind, tail = "") => `/api/admin/accidents/${kind}${tail}`;
const send = (kind: AccidentKind, tail: string, body: unknown, method = "POST"): Promise<Done> => adminCall(url(kind, tail), { method, body: JSON.stringify(body) });

/** 상태 칸의 "끝나지 않은 것"(OPEN)과 "전체"(ALL), 기한 체크는 화면의 값이라 서버 조건으로 바꿔 보낸다 */
export function fetchAccidents(q: URLSearchParams): Promise<AccidentPage> {
  const p = new URLSearchParams(q), status = p.get("status"), kind: AccidentKind = p.get("kind") === "pickup" ? "pickup" : "shipment";
  p.delete("kind");
  if (status === "OPEN" || status === "ALL") p.delete("status");
  if (status === "OPEN") p.set("openOnly", "true");
  if (p.get("noticeSoon") === "true") p.set("noticeDueDays", String(NOTICE_SOON_DAYS));
  p.delete("noticeSoon");
  p.set("sort", "DUE");
  return adminCall(url(kind, `?${p}`));
}
export const fetchAccident = (kind: AccidentKind, id: string): Promise<AccidentDetail> => adminCall(url(kind, `/${encodeURIComponent(id)}`));
export const fetchAccidentBox = (kind: AccidentKind, waybillId: number): Promise<AccidentBoxView> => adminCall(url(kind, `/boxes/${waybillId}`));
export const fetchAccidentAdmins = (kind: AccidentKind): Promise<Row[]> => adminCall(url(kind, "/admins"));

export const registerAccident = (kind: AccidentKind, b: RegisterInput) => send(kind, "", b);
export const editAccident = (kind: AccidentKind, id: number, b: { description: string | null; responsibleAdminId: number | null; nextFollowupAt: string | null; rowVersion: number }) => send(kind, `/${id}`, b, "PUT");
export const changeAccidentType = (kind: AccidentKind, id: number, b: { type: string; recoveredDt: string | null; rowVersion: number }) => send(kind, `/${id}/type`, b, "PUT");
export const linkAccidentItems = (kind: AccidentKind, id: number, b: { requestItemIds: number[]; rowVersion: number }) => send(kind, `/${id}/items`, b);
export const acceptAccident = (kind: AccidentKind, id: number, b: { caseNo: string; at: string; rowVersion: number }) => send(kind, `/${id}/acceptance`, b);
export const claimAccident = (kind: AccidentKind, id: number, b: { amount: number; at: string; expectedMethodCd: string | null; rowVersion: number }) => send(kind, `/${id}/claim`, b);
export const requestSupplement = (kind: AccidentKind, id: number, b: { at: string; dueDt: string | null; rowVersion: number }) => send(kind, `/${id}/supplement-request`, b);
/** 일시 하나만 받는 처리 셋 */
export const stampAccident = (kind: AccidentKind, id: number, step: "notification" | "proof" | "supplement", b: { at: string; rowVersion: number }) => send(kind, `/${id}/${step}`, b);
export type DecisionInput = { decisionCd: string; approvedAmt: number; rejectionReason: string | null; at: string; rowVersion: number };
export const decideAccident = (kind: AccidentKind, id: number, b: DecisionInput, correct: boolean) => send(kind, `/${id}/decision`, b, correct ? "PUT" : "POST");
export const objectAccident = (kind: AccidentKind, id: number, b: { ground: string; at: string; rowVersion: number }) => send(kind, `/${id}/objection`, b);
/** totalAmt는 이번에 받은 돈이 아니라 지금까지 받은 합계다 */
export const receiveAccident = (kind: AccidentKind, id: number, b: { totalAmt: number; at: string; rowVersion: number }) => send(kind, `/${id}/received`, b, "PUT");
export const closeAccident = (kind: AccidentKind, id: number, b: { reasonCd: string; reasonDesc: string; rowVersion: number }) => send(kind, `/${id}/close`, b);

export const changeClaim = (kind: AccidentKind, id: number, b: { amount: number; rowVersion: number }) => send(kind, `/${id}/claim`, b, "PUT");

// ---- 승인 요청 (DC-281 A). 요청만으로는 사고의 금액도 상태도 바뀌지 않는다
export type ApprovalAsk = { typeCd: string; amount: number; closeReasonCd?: string; recoveredDt?: string; recoveredItemCondition?: string; reason: string; requestKey: string; rowVersion: number };
/** reason은 무효이면 그 까닭 */
export type ApprovalOutcome = { approvalRequestId: number; statusCd: string; reason?: string | null; rowVersion: number };
export type ApprovalDetail = { request: Row; evidence: { n: number; type: string; size: number }[]; actions: Record<"APPROVE" | "REJECT" | "WITHDRAW", string | null> };
export const APPROVAL_KEYS = ["statusCd", "typeCd", "kind", "requestedBy", "decidable", "page", "size"] as const;
export const EVIDENCE_MAX = 5, EVIDENCE_BYTES = 10 * 1024 * 1024, APPROVAL_TEXT_MAX = 500;

const approvalUrl = (tail = "") => `/api/admin/accident-approvals${tail}`;
export function askApproval(kind: AccidentKind, id: number, b: ApprovalAsk, files: File[]): Promise<ApprovalOutcome> {
  const f = new FormData();
  f.append("request", new Blob([JSON.stringify(b)], { type: "application/json" }));
  files.forEach((x) => f.append("files", x));
  return adminCall(url(kind, `/${id}/approval-requests`), { method: "POST", body: f });
}
/** 상태 "전체"(ALL)는 화면의 값이라 빼고 보낸다 */
export function fetchApprovals(q: URLSearchParams): Promise<AccidentPage> {
  const p = new URLSearchParams(q);
  if (p.get("statusCd") === "ALL") p.delete("statusCd");
  return adminCall(approvalUrl(`?${p}`));
}
export const fetchApproval = (id: string): Promise<ApprovalDetail> => adminCall(approvalUrl(`/${encodeURIComponent(id)}`));
export const fetchApprovalCount = (): Promise<{ pendingCnt: number }> => adminCall(approvalUrl("/pending-count"));
export const downloadEvidence = (id: number, n: number) => adminDownload(approvalUrl(`/${id}/evidence/${n}`));
export const decideApproval = (id: number, step: "approve" | "reject" | "withdraw", b: { reason: string | null; rowVersion: number }): Promise<ApprovalOutcome> =>
  adminCall(approvalUrl(`/${id}/${step}`), { method: "POST", body: JSON.stringify(b) });
export const approvalPath = (id: number | string) => `/delivery-accidents/approvals?id=${id}`;

// 상품을 이으면 박스 줄의 행 버전도 바뀌어 출고·회수 상세를 함께 다시 읽는다
const KEYS = ["accident", "accidents", "accidentBox", "shipment", "pickup", "accidentApprovals", "accidentApproval", "accidentApprovalCount"];
export const useAccidentAction = <V, R = Done>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(KEYS, fn, onDone);

export const accidentPath = (kind: AccidentKind, id: unknown) => `/delivery-accidents/${kind}/${id}`;

/** 상품 이름. 사은품은 이름이 오지 않아 "사은품"으로, 모르면 지어내지 않고 번호로 */
export const accidentItemName = (l: AccidentLine) =>
  l.itemNm ? [l.itemNm, [l.colorNm, l.sizeNm].filter(Boolean).join(" / ")].filter(Boolean).join(" · ") : l.targetTypeCd === "ORDER_FREEBIE" ? "사은품" : `상품 번호 ${l.requestItemId}`;

/** 이 사고에 이은 상품인지 */
export const isLinked = (l: AccidentLine, accidentId: number) => l.lossAccidentId === accidentId || l.damageAccidentId === accidentId;

/** 원 단위 정수만. 쉼표는 빼고 읽는다 */
export const wonOf = (s: string): number | null => (/^\d{1,12}$/.test(s.replace(/[,\s]/g, "")) ? Number(s.replace(/[,\s]/g, "")) : null);

const UNKNOWN_REASON = "자세한 내용을 표시할 수 없음";
/** 상태 이력의 상세 까닭. 배상 처리는 서버가 정한 모양의 JSON으로 남기므로 칸을 골라 글로 푼다. 모르는 모양은 원문을 보이지 않는다 */
export function historyText(cn: unknown, wonText: (n: unknown) => string, dateTimeText: (s: unknown) => string, adminName: (id: unknown) => string): string {
  const s = typeof cn === "string" ? cn.trim() : "";
  if (!s.startsWith("{")) return s;
  let j: Row;
  try { j = JSON.parse(s) as Row; } catch { return UNKNOWN_REASON; }
  switch (j.f) {
    case "ACCIDENT_CLAIM/1": return j.before === null || j.before === undefined ? `청구액 ${wonText(j.amount)}` : `청구액 ${wonText(j.before)} → ${wonText(j.amount)}`;
    case "ACCIDENT_DECISION/1": return `청구 ${wonText(j.claim)} 가운데 ${wonText(j.approved)} 승인, 결정 ${dateTimeText(j.at)}`;
    case "ACCIDENT_OBJECTION/1": return `근거: ${String(j.ground ?? "")}`;
    case "ACCIDENT_APPROVAL/1": return `${wonText(j.claimMax)} → ${wonText(j.accepted)}, 승인 ${adminName(j.approvedBy)} (요청 ${adminName(j.requestedBy)}): ${String(j.reason ?? "")}`;
    case "ACCIDENT_REPAYMENT/1": return `${wonText(j.repay)} 반환, 승인 ${adminName(j.approvedBy)} (요청 ${adminName(j.requestedBy)}): ${String(j.reason ?? "")}`;
    // 승인 요청 표가 생긴 뒤의 모양 (DC-281 A): 글은 요청에 있고 이력에는 번호, 금액, 두 사람만 남는다
    case "ACCIDENT_APPROVAL/2": return `${wonText(j.claimMax)} → ${wonText(j.accepted)}, 승인 ${adminName(j.approvedBy)} (요청 #${String(j.req)} ${adminName(j.requestedBy)})`;
    case "ACCIDENT_REPAYMENT/2": return `${wonText(j.repay)} 반환, 승인 ${adminName(j.approvedBy)} (요청 #${String(j.req)} ${adminName(j.requestedBy)})`;
    default: return UNKNOWN_REASON;
  }
}

/** 승인을 적은 이력이면 그 요청의 번호 */
export const historyRequest = (cn: unknown): string | null => (typeof cn === "string" && /"f":"ACCIDENT_(APPROVAL|REPAYMENT)\/2"/.test(cn) ? cn.match(/"req":(\d+)/)?.[1] ?? null : null);

/** 서버가 센 남은 날을 글로 */
export const daysLeftText = (n: unknown) => (typeof n !== "number" ? "" : n < 0 ? `${-n}일 지남` : n === 0 ? "오늘까지" : `${n}일 남음`);

/** 입력 칸의 "2026-12-06T10:00"을 서버의 일시로 */
export const at = (v: string) => `${v}:00`;
/** 사고 내용의 상한 (서버와 같음) */
export const CONTENT_MAX = 334;
