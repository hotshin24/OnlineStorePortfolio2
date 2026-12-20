import { adminCall } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";

// 관리자 33 대시보드 API (구현 IM-951~IM-953). 응답 { name, baseAt, sections }, 권한 없는 구역은 sections에 없음.
// 칸 모양은 대시보드마다 달라 Row(키 → 값)로 받아 화면에서 읽는다.

export type Row = Record<string, unknown>;
export type Dashboard = { name: string; baseAt: string; sections: Row };

export function fetchDashboard(name: string, days?: number): Promise<Dashboard> {
  return adminCall(`/api/admin/dashboards/${name}${days ? `?days=${days}` : ""}`);
}

/** 최근 가입 회원 10명 (이름 가림, 회원 목록과 같은 열람 사유·접속 기록) */
export function fetchRecentMembers(reason: AccessReason): Promise<Row[]> {
  return adminCall("/api/admin/dashboards/members/recent", { headers: reasonHeaders(reason) });
}

/** 숫자 칸 읽기 (없으면 0) */
export function n(v: unknown): number {
  return typeof v === "number" ? v : Number(v ?? 0) || 0;
}

/** 구역 하나 (없으면 undefined: 권한 없음) */
export function sec<T = Row>(d: Dashboard | undefined, key: string): T | undefined {
  return d?.sections[key] as T | undefined;
}

/** 줄 목록 */
export function rows(v: unknown): Row[] {
  return Array.isArray(v) ? (v as Row[]) : [];
}
