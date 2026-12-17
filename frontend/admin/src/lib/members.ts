import { adminCall } from "./api";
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
