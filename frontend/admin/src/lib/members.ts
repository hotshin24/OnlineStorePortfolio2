import { adminCall, adminDownload } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";
import type { Row } from "./orders";

// 관리자 12 회원 관리 (설계 관리자_회원_화면.pdf ①~③, API IM-313~IM-321·IM-670~IM-676, 화면 IM-677~IM-682).
// 목록·상세·가림 해제는 열람 사유 머리글이 필요하고(접속 기록), 수동 등급 API는 이름·연락처가 없어 사유가 없다.

export const MEMBER_KEYS = ["from", "to", "status", "memberNo", "email", "phone", "name", "grade", "includeTest", "page", "size"] as const;

export type MemberPage = { page: number; size: number; totalCnt: number; items: Row[]; condition: string };
export type MemberDetail = { member: Row; gradeHists: Row[]; consents: Row[]; activeDeviceCnt: number; recentOrders: Row[] };
export type MemberUnmasked = { memberNo: string; groups: string[]; contact?: { email: string | null; mobilePhone: string | null }; identity?: { memberNm: string | null; birthDt: string | null } };

/** 화면 조건 → API: 테스트 계정 포함을 고르지 않으면 excludeTest=true (IM-678 A 반영 해석, API 기본값은 이전처럼 포함) */
export function fetchMembers(p: URLSearchParams, reason: AccessReason): Promise<MemberPage> {
  const q = new URLSearchParams(p);
  if (q.get("includeTest") !== "true") q.set("excludeTest", "true");
  q.delete("includeTest");
  return adminCall(`/api/admin/members?${q}`, { headers: reasonHeaders(reason) });
}

/** 개인정보 다운로드 (IM-690~IM-696, 화면 IM-705~IM-708): 목록과 같은 조건을 본문으로, 파일 암호도 본문(주소·기록에 남지 않게) */
export const MEMBER_DOWNLOAD_GROUPS: [string, string][] = [["NAME", "이름"], ["MOBILE_PHONE", "휴대폰"], ["EMAIL", "이메일"]];

export function downloadMembers(p: URLSearchParams, groups: string[], reason: AccessReason, filePassword: string): Promise<string> {
  const v = (k: string) => p.get(k) || null;
  const body = { from: v("from"), to: v("to"), status: v("status"), memberNo: v("memberNo"), email: v("email"), phone: v("phone"),
    name: v("name"), grade: v("grade"), excludeTest: p.get("includeTest") !== "true", groups, filePassword };
  return adminDownload("/api/admin/members/download", { method: "POST", headers: reasonHeaders(reason), body: JSON.stringify(body) });
}

export function fetchMember(memberNo: string, reason: AccessReason): Promise<MemberDetail> {
  return adminCall(`/api/admin/members/${encodeURIComponent(memberNo)}`, { headers: reasonHeaders(reason) });
}

export function unmaskMember(memberNo: string, groups: string[], reason: AccessReason): Promise<MemberUnmasked> {
  return adminCall(`/api/admin/members/${encodeURIComponent(memberNo)}/unmask`, { method: "POST", headers: reasonHeaders(reason), body: JSON.stringify({ groups }) });
}

// ---------------------------------------------------------------- 수동 등급 (IM-680 C: 따로 쪽)

export type Grade = { gradeId: number; gradeCd: string; gradeNm: string; gradeOrderSn: number; discountRt: number | null; pointAccumulationRt: number | null; freeShippingYn: string };
export type GradeState = { memberNo: string; memberStatusCd: string; gradeCd: string; gradeAppliedAt: string | null; manualGradeYn: string;
  manualGradeEndDt: string | null; manualGradeReasonDesc: string | null; baseGradeCd: string | null };

export const fetchGrades = () => adminCall<Grade[]>("/api/admin/members/grades");
export const fetchManualGrades = () => adminCall<GradeState[]>("/api/admin/members/manual-grades");
export const fetchGradeState = (memberNo: string) => adminCall<GradeState>(`/api/admin/members/${encodeURIComponent(memberNo)}/grade`);

const seen = (s: GradeState) => ({ gradeAppliedAt: s.gradeAppliedAt, manualGradeEndDt: s.manualGradeEndDt });

export const assignManualGrade = (s: GradeState, gradeCd: string, endDt: string, reason: string) =>
  adminCall(`/api/admin/members/${encodeURIComponent(s.memberNo)}/manual-grade`, { method: "PUT", body: JSON.stringify({ gradeCd, endDt, reason, seen: seen(s) }) });
export const endManualGrade = (s: GradeState, reason: string) =>
  adminCall(`/api/admin/members/${encodeURIComponent(s.memberNo)}/manual-grade/end`, { method: "POST", body: JSON.stringify({ reason, seen: seen(s) }) });

// ---------------------------------------------------------------- 고객 요청 대신 처리 (API IM-882~IM-885, 화면 IM-901 A: 관련 카드마다 단추)

export type RequestOptions = { verificationMethods: Record<string, string>; adItems: string[] };
export type Verification = { method: string; note: string };

export const fetchRequestOptions = () => adminCall<RequestOptions>("/api/admin/members/request-options");
const path = (no: string, tail: string) => `/api/admin/members/${encodeURIComponent(no)}/${tail}`;

export const logoutAll = (no: string, verification: Verification) =>
  adminCall<{ loggedOut: boolean }>(path(no, "logout-all"), { method: "POST", body: JSON.stringify({ verification }) });
export const requestWithdrawal = (no: string, verification: Verification, reasonCd: string | null, reasonDesc: string | null) =>
  adminCall<{ scheduledAt: string }>(path(no, "withdrawal-requests"), { method: "POST", body: JSON.stringify({ verification, reasonCd, reasonDesc }) });
export const refuseAds = (no: string, verification: Verification, items: string[]) =>
  adminCall<{ changedItems: string[] }>(path(no, "ad-refusals"), { method: "POST", body: JSON.stringify({ verification, items }) });
export const setTestAccount = (no: string, testAccount: boolean, reason: string) =>
  adminCall<{ testAccount: boolean; changed: boolean }>(path(no, "test-account"), { method: "PUT", body: JSON.stringify({ testAccount, reason }) });
