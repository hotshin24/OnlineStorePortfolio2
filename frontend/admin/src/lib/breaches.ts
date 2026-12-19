import { adminCall, adminDownload } from "./api";

// 개인정보 유출 대응 (메뉴 SYS_PII_BREACH, API IM-898 A·IM-899 A, 화면 IM-902 A·IM-903 B).
// 사고는 따로 테이블이 없고 관리자 작업 로그(PII_BREACH_RESPONSE)의 단계 행으로 남는다. 회원 개인정보는 보이지 않는다(회원 ID·건수만).

export type Row = Record<string, unknown>;
export type Incident = { detectedDt: string; title: string; leakedItems: string; leakedAtDesc: string; causeDesc: string; measuresDesc: string; remedyDesc: string; contactDesc: string };
export type BreachStep = { adminActionLogId: number; loggedAt: string; adminUserId: number; adminNm: string | null; step: string; ref: Row };
export type BreachDetail = { incidentNo: string; steps: BreachStep[]; pendingTargetCnt: number | null; pendingRequestedBy: number | null; sent: boolean };

export const STEP_NAME: Record<string, string> = {
  DETECTED: "사고 등록 (인지)", NOTICE_REQUESTED: "통지 대상 올림", NOTICE_SENT: "통지 발송",
  POSTING_STARTED: "홈페이지 게시 시작", POSTING_ENDED: "홈페이지 게시 종료", REPORTED: "신고", CLOSED: "종결",
};
/** 관리자가 직접 기록하는 단계 (서버 FREE_STEPS) */
export const FREE_STEPS: [string, string][] = ["POSTING_STARTED", "POSTING_ENDED", "REPORTED", "CLOSED"].map((s) => [s, STEP_NAME[s]]);

export const INCIDENT_FIELDS: [keyof Incident, string, number][] = [
  ["title", "사고 제목", 100], ["leakedItems", "유출된 개인정보 항목", 500], ["leakedAtDesc", "유출 시점", 200], ["causeDesc", "유출 경위", 1000],
  ["measuresDesc", "대응 조치", 1000], ["remedyDesc", "피해 구제 절차", 1000], ["contactDesc", "신고·상담 연락처", 200],
];

const parse = (v: unknown): Row => {
  if (v && typeof v === "object") return v as Row;
  try { return JSON.parse(String(v ?? "{}")) as Row; } catch { return {}; }
};

export const fetchBreaches = () => adminCall<Row[]>("/api/admin/pii-breaches");
export async function fetchBreach(no: string): Promise<BreachDetail> {
  const d = await adminCall<{ incidentNo: string; steps: Row[]; pendingTargetCnt: number | null; pendingRequestedBy: number | null; sent: boolean }>(
    `/api/admin/pii-breaches/${encodeURIComponent(no)}`);
  return { ...d, steps: d.steps.map((s) => ({ ...(s as unknown as BreachStep), ref: parse(s.referenceJson) })) };
}
export const registerBreach = (i: Incident) => adminCall<{ incidentNo: string }>("/api/admin/pii-breaches", { method: "POST", body: JSON.stringify(i) });
export const downloadTargetTemplate = () => adminDownload("/api/admin/pii-breaches/target-template");

export function requestNotice(no: string, file: File | null, accessLogIds: number[]) {
  const fd = new FormData();
  if (file) fd.append("file", file);
  const q = new URLSearchParams();
  accessLogIds.forEach((id) => q.append("downloadAccessLogIds", String(id)));
  return adminCall<{ targetCnt: number; unknownMemberNos: string[] }>(`/api/admin/pii-breaches/${encodeURIComponent(no)}/notice-requests?${q}`, { method: "POST", body: fd });
}
export const sendNotice = (no: string, targetCnt: number) =>
  adminCall<{ requestedCnt: number }>(`/api/admin/pii-breaches/${encodeURIComponent(no)}/send`, { method: "POST", body: JSON.stringify({ targetCnt }) });
export const recordStep = (no: string, step: string, memo: string) =>
  adminCall(`/api/admin/pii-breaches/${encodeURIComponent(no)}/steps`, { method: "POST", body: JSON.stringify({ step, memo }) });
