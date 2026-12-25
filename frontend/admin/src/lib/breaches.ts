import { adminCall, adminDownload } from "./api";

// 개인정보 유출 대응 (메뉴 SYS_PII_BREACH, API IM-898 A·IM-899 A, 화면 IM-902 A·IM-903 B, 의심·확정·추가·유출 아님 통지는 STB-99, 유출화면-1 A).
// 사고는 따로 테이블이 없고 관리자 작업 로그(PII_BREACH_RESPONSE)의 단계 행으로 남는다. 회원 개인정보는 보이지 않는다(회원 ID·건수만).

export type Row = Record<string, unknown>;
export type LeakStatus = "SUSPECTED" | "CONFIRMED" | "NOT_LEAKED";
export type NoticeKind = "SUSPECTED" | "CONFIRMED" | "ADDITIONAL" | "NOT_LEAKED";
export type Content = { leakedItems: string; leakedAtDesc: string; causeDesc: string; selfProtectionDesc: string; measuresDesc: string; remedyDesc: string; rightsDesc: string; contactDesc: string };
export type Incident = { detectedAt: string; judgedAt: string; leakStatus: LeakStatus; title: string; responsibleAdminUserId: number | null; content: Partial<Content> };
export type BreachStep = { adminActionLogId: number; loggedAt: string; adminUserId: number; adminNm: string | null; step: string; ref: Row };
export type Due = { kind: NoticeKind; dueAt: string; sentAt: string | null; overdue: boolean };
export type Notice = { noticeSn: number; kind: NoticeKind; sentAt: string; sentBy: number; requestedCnt: number; deliveredCnt: number; waitingCnt: number; failedCnt: number };
export type Pending = { noticeRequestLogId: number; kind: NoticeKind; targetCnt: number; unreachableCnt: number; requestedBy: number; usable: boolean };
/** 늦은 일: 의심 통지, 확정 통지, 기관 신고 */
export type DelayFor = "SUSPECTED" | "CONFIRMED" | "REPORT";
export type DelayReason = "URGENT_ACTION" | "UNAVOIDABLE" | "NOT_LEGAL";
export type BreachDetail = {
  incidentNo: string; leakStatus: LeakStatus; detectedAt: string; suspectedAt: string | null; confirmedAt: string | null; lastFoundAt: string | null; responsibleAdminUserId: number | null; responsibleAdminNm: string | null;
  content: Partial<Content>; missingItems: Partial<Record<NoticeKind, string[]>>; allowedKinds: NoticeKind[]; pending: Pending | null; dues: Due[];
  reportDueAt: string | null; reportedAt: string | null; notices: Notice[]; awaitingResultCnt: number; delayReasons: Partial<Record<DelayFor, DelayReason>>; delayReasonMissing: DelayFor[]; closed: boolean; steps: BreachStep[];
};

export const LEAK_STATUS: Record<LeakStatus, string> = { SUSPECTED: "유출 의심", CONFIRMED: "유출 확정", NOT_LEAKED: "유출 아님" };
export const NOTICE_KIND: Record<NoticeKind, string> = { SUSPECTED: "의심 통지", CONFIRMED: "확정 통지", ADDITIONAL: "추가 통지", NOT_LEAKED: "유출 아님 통지" };
export const STEP_NAME: Record<string, string> = {
  DETECTED: "사고 등록", CONTENT_UPDATED: "통지 내용 고침", STATUS_CHANGED: "상태 바꿈", ASSIGNED: "담당자 바꿈", NOTICE_REQUESTED: "통지 대상 올림", NOTICE_SENT: "통지 발송",
  POSTING_STARTED: "홈페이지 게시 시작", POSTING_ENDED: "홈페이지 게시 종료", REPORTED: "신고", DELAY_REASON: "기한을 넘긴 까닭", ADDITIONAL_FOUND: "추가로 확인함", CLOSED: "종결",
};
/** 관리자가 직접 기록하는 단계 (서버 FREE_STEPS) */
export const FREE_STEPS: [string, string][] = ["POSTING_STARTED", "POSTING_ENDED", "REPORTED", "DELAY_REASON", "ADDITIONAL_FOUND", "CLOSED"].map((s) => [s, STEP_NAME[s]]);

export const DELAY_FOR: Record<DelayFor, string> = { SUSPECTED: "의심 통지", CONFIRMED: "확정 통지", REPORT: "기관 신고" };
export const DELAY_REASON: Record<DelayReason, string> = { URGENT_ACTION: "추가 유출을 막는 긴급한 조치", UNAVOIDABLE: "천재지변이나 그 밖의 부득이한 사유", NOT_LEGAL: "법에 정한 까닭이 아님" };
/** 긴급한 조치는 확정 통지에만 법이 정한 까닭이다 (시행령 39조 1항 단서). 서버도 같은 규칙으로 거절한다 */
export const delayReasonsOf = (f: DelayFor) => (Object.entries(DELAY_REASON) as [DelayReason, string][]).filter(([r]) => r !== "URGENT_ACTION" || f === "CONFIRMED");

/** 통지 내용 8칸 (개인정보 보호법 34조 1항 1~6호). 권리 칸은 의심 통지의 법정 항목이 아니라 의심으로 등록할 때는 비워도 된다 */
export const CONTENT_FIELDS: [keyof Content, string, number][] = [
  ["leakedItems", "유출 항목", 500], ["leakedAtDesc", "유출 시점", 200], ["causeDesc", "유출 경위", 1000], ["selfProtectionDesc", "고객이 피해를 줄이는 방법", 1000],
  ["measuresDesc", "대응 조치", 1000], ["remedyDesc", "피해 구제 절차", 1000], ["rightsDesc", "손해배상·분쟁조정 등 권리와 행사 방법", 1000], ["contactDesc", "신고·상담 부서와 연락처", 200],
];
/** 권리 칸의 예시 (9번 법 대조, 개인정보 보호법 39조·39조의2·43조). 담당자가 고칠 수 있다 */
export const RIGHTS_EXAMPLE = "회사에 손해배상을 청구할 수 있습니다(개인정보 보호법 39조). 손해액을 증명하기 어려우면 300만 원 이하의 범위에서 법정손해배상을 청구할 수 있습니다(39조의2). 개인정보 분쟁조정위원회에 조정을 신청할 수도 있습니다(43조).";

const parse = (v: unknown): Row => {
  if (v && typeof v === "object") return v as Row;
  try { return JSON.parse(String(v ?? "{}")) as Row; } catch { return {}; }
};

export const fetchBreaches = () => adminCall<Row[]>("/api/admin/pii-breaches");
export async function fetchBreach(no: string): Promise<BreachDetail> {
  const d = await adminCall<Omit<BreachDetail, "steps"> & { steps: Row[] }>(`/api/admin/pii-breaches/${encodeURIComponent(no)}`);
  return { ...d, steps: d.steps.map((s) => ({ ...(s as unknown as BreachStep), ref: parse(s.referenceJson) })) };
}
export const fetchResponsibleAdmins = () => adminCall<{ responsibleAdmins: { adminUserId: number; adminNm: string }[] }>("/api/admin/pii-breaches/options");
const at = (no: string, tail: string) => `/api/admin/pii-breaches/${encodeURIComponent(no)}/${tail}`;
export const updateContent = (no: string, c: Partial<Content>) => adminCall(at(no, "content"), { method: "PUT", body: JSON.stringify(c) });
export const changeStatus = (no: string, leakStatus: LeakStatus, judgedAt: string, memo: string) => adminCall(at(no, "status"), { method: "POST", body: JSON.stringify({ leakStatus, judgedAt, memo }) });
export const assignResponsible = (no: string, responsibleAdminUserId: number) => adminCall(at(no, "responsible"), { method: "PUT", body: JSON.stringify({ responsibleAdminUserId }) });
export const registerBreach = (i: Incident) => adminCall<{ incidentNo: string }>("/api/admin/pii-breaches", { method: "POST", body: JSON.stringify(i) });
export const downloadTargetTemplate = () => adminDownload("/api/admin/pii-breaches/target-template");

export type NoticeRequest = { kind: NoticeKind; file: File | null; accessLogIds: number[]; includeSuspected: boolean; noticeDesc: string; foundAt: string | null; allConfirmedSent: boolean };
export function requestNotice(no: string, r: NoticeRequest) {
  const fd = new FormData();
  if (r.file) fd.append("file", r.file);
  const q = new URLSearchParams({ kind: r.kind, includeSuspected: String(r.includeSuspected), allConfirmedSent: String(r.allConfirmedSent) });
  if (r.noticeDesc.trim()) fd.append("noticeDesc", r.noticeDesc.trim());
  if (r.foundAt) q.set("foundAt", r.foundAt);
  r.accessLogIds.forEach((id) => q.append("downloadAccessLogIds", String(id)));
  return adminCall<{ targetCnt: number; alreadyNotifiedCnt: number; unreachableCnt: number; unknownMemberNos: string[] }>(`${at(no, "notice-requests")}?${q}`, { method: "POST", body: fd });
}
export const sendNotice = (no: string, p: Pending) =>
  adminCall<{ requestedCnt: number }>(at(no, "send"), { method: "POST", body: JSON.stringify({ noticeRequestLogId: p.noticeRequestLogId, targetCnt: p.targetCnt }) });
export type StepInput = { step: string; memo: string; delayFor?: DelayFor; delayReasonCd?: DelayReason; foundAt?: string };
export const recordStep = (no: string, s: StepInput) =>
  adminCall(`/api/admin/pii-breaches/${encodeURIComponent(no)}/steps`, { method: "POST", body: JSON.stringify(s) });
