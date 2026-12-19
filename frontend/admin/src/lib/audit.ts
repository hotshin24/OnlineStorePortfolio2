import { useQuery } from "@tanstack/react-query";
import { adminCall } from "./api";
import { MENUS } from "../config/menu";

// 관리자 16 감사 기록 API (구현 IM-522~IM-530, 화면 IM-729~IM-734). 조회 7개는 모두 접속 기록에 남고 사유는 SYSTEM_OPERATION 고정(머리글 없음)
export type Row = Record<string, unknown>;
export type Page = { page: number; size: number; totalCnt: number; from: string; to: string; items: Row[]; condition: string };
export type AccessPage = { page: Page; typeCounts: Record<string, number> | null };
export type AuditAdmin = { adminUserId: number; loginId: string; adminNm: string; adminUserStatusCd: string };
export type Review = {
  from: string; to: string; piiAccessCnt: number; downloadCnt: number; bulkDownloadCnt: number; otherReasonCnt: number; loginFailureCnt: number;
  noPermissionCnt: number; offHoursCnt: number; offHours: Row[]; loginFailureStreakCnt: number; loginFailureStreaks: Row[];
  basis: Row; lastReview: Row | null; nextReviewDueDt: string | null;
};

const qs = (p: URLSearchParams, drop: string[] = ["id"]) => {
  const q = new URLSearchParams(p);
  for (const k of drop) q.delete(k);
  return q.toString();
};
export const fetchAccessLogs = (p: URLSearchParams) => adminCall<AccessPage>(`/api/admin/pii-access-logs?${qs(p)}`);
export const fetchAccessLog = (id: number) => adminCall<Row>(`/api/admin/pii-access-logs/${id}`);
export const fetchAccessSubjects = (id: number, page: number) => adminCall<Page>(`/api/admin/pii-access-logs/${id}/subjects?page=${page}&size=100`);
export const fetchReview = (from: string, to: string) => adminCall<Review>(`/api/admin/pii-access-review?from=${from}&to=${to}`);
export const completeReview = (from: string, to: string, actionCn: string) =>
  adminCall<Row>("/api/admin/pii-access-review/complete", { method: "POST", body: JSON.stringify({ from, to, actionCn }) });
export const fetchActionLogs = (p: URLSearchParams) => adminCall<Page>(`/api/admin/admin-action-logs?${qs(p)}`);
export const fetchActionLog = (id: number) => adminCall<Row>(`/api/admin/admin-action-logs/${id}`);
export const fetchDataChanges = (p: URLSearchParams) => adminCall<Page>(`/api/admin/data-change-logs?${qs(p)}`);
export const fetchDataChange = (id: number) => adminCall<Row>(`/api/admin/data-change-logs/${id}`);

/** 관리자 고를 값 (IM-733 A) */
export function useAuditAdmins() {
  return useQuery({ queryKey: ["auditOptions"], queryFn: () => adminCall<{ admins: AuditAdmin[] }>("/api/admin/audit-options"), staleTime: 300_000 });
}

export const dt = (v: unknown) => (v ? String(v).replace("T", " ").slice(0, 19) : "-");

/** 지난 달 1일 ~ 말일 (점검 기본 기간) */
export function lastMonth(): { from: string; to: string } {
  const now = new Date();
  const f = new Date(now.getFullYear(), now.getMonth() - 1, 1);
  const t = new Date(now.getFullYear(), now.getMonth(), 0);
  const s = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  return { from: s(f), to: s(t) };
}

export const AUDIT_NOTE = "이 화면 조회도 개인정보 접속 기록에 남습니다(사유: 시스템 운영). 기록은 고치거나 지울 수 없습니다.";

/** 화면 기능 코드(= 메뉴 코드) → 메뉴 이름 */
export function menuName(cd: unknown): string {
  if (!cd) return "-";
  return MENUS.find((m) => m.code === cd)?.name ?? String(cd);
}

// ---------------------------------------------------------------- 개인정보 파기 결과 확인 (배치 BT-31 A, 시스템 SY-42 A, 화면 IM-905 A)
export type PurgeSummary = { from: string; to: string; jobs: Row[]; runCnt: number; failedCnt: number; notRunJobCnt: number;
  lastReview: Row | null; nextReviewDueDt: string | null; reviewCycleMonths: number };
export const fetchPurgeReview = (from: string, to: string) => adminCall<PurgeSummary>(`/api/admin/pii-purge-review?from=${from}&to=${to}`);
export const completePurgeReview = (from: string, to: string, actionCn: string) =>
  adminCall<{ adminActionLogId: number; nextReviewDueDt: string }>("/api/admin/pii-purge-review/complete", { method: "POST", body: JSON.stringify({ from, to, actionCn }) });
