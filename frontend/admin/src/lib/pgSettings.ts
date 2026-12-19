import { useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall } from "./api";

// 관리자 25 PG 설정 (메뉴 PAY_PG_SETTING, AD-54 A, 백엔드 IM-878~IM-880, 화면 IM-886~IM-889).
// 행 하나가 라우팅·카드사 계약·코드 대응 중 하나다. 응답 키는 camelCase, NULL 칸은 null. 모든 변경 본문에 화면에서 본 수정 일시 expectUpdatedAt.

export type PgRow = Record<string, unknown> & {
  pgSettingId: number; pgSettingTypeCd: PgType; state: "ACTIVE" | "SCHEDULED" | "ENDED"; updatedAt: string | null; createdAt: string;
};
export type PgType = "ROUTING" | "CARD_CONTRACT" | "CODE_MAPPING";
export type PgOptions = {
  pgs: { code: string; name: string }[];
  codes: Record<string, [string, string][]>;           // 칸 이름(예: ROUTING_SCOPE_CD) → [코드, 이름]
  standardCodes: Record<string, [string, string][]>;   // 대응 코드 그룹 → 표준 코드 [코드, 이름]
};
export type PgSaved = { setting: PgRow; filledPaymentCnt: number; resolvedExceptionCnt: number };

const BASE = "/api/admin/pg-settings";
const PATH: Record<PgType, string> = { ROUTING: "routings", CARD_CONTRACT: "card-contracts", CODE_MAPPING: "code-mappings" };

export const PG_TABS: { type: PgType; path: string; text: string }[] = [
  { type: "ROUTING", path: "/pg-settings", text: "라우팅" },
  { type: "CARD_CONTRACT", path: "/pg-settings/card-contracts", text: "카드사 계약" },
  { type: "CODE_MAPPING", path: "/pg-settings/code-mappings", text: "코드 대응" },
];

export const PG_STATE: [string, string][] = [["ACTIVE", "적용 중"], ["SCHEDULED", "예정"], ["ENDED", "끝남"]];

export function fetchPgSettings(type: PgType, pgCd: string, method: string, state: string): Promise<PgRow[]> {
  const q = new URLSearchParams({ type });
  if (pgCd) q.set("pgCd", pgCd);
  if (method) q.set("method", method);
  if (state) q.set("state", state);
  return adminCall(`${BASE}?${q}`);
}

export const fetchPgSetting = (id: number): Promise<PgRow> => adminCall(`${BASE}/${id}`);

export function usePgOptions() {
  return useQuery({ queryKey: ["pgOptions"], queryFn: () => adminCall<PgOptions>(`${BASE}/options`), staleTime: 60_000 });
}

export function usePgRefresh() {
  const qc = useQueryClient();
  return () => {
    void qc.invalidateQueries({ queryKey: ["pgSettings"] });
    void qc.invalidateQueries({ queryKey: ["pgSetting"] });
  };
}

const send = <T,>(path: string, method: string, body: unknown) => adminCall<T>(path, { method, body: JSON.stringify(body) });

/** 등록 (confirmLastRoute: 그 수단의 마지막 라우팅이라는 경고를 보고도 저장, IM-889 A) */
export const createPg = (type: PgType, body: Record<string, unknown>) =>
  send<PgSaved>(`${BASE}/${PATH[type]}`, "POST", { ...body });

export const updatePg = (r: PgRow, body: Record<string, unknown>, confirmLastRoute = false) =>
  send<PgSaved>(`${BASE}/${r.pgSettingId}`, "PUT", { ...body, expectUpdatedAt: r.updatedAt ?? null, ...(confirmLastRoute ? { confirmLastRoute: true } : {}) });

export const deletePg = (r: PgRow, confirmLastRoute = false) =>
  send<void>(`${BASE}/${r.pgSettingId}/delete`, "POST", { expectUpdatedAt: r.updatedAt ?? null, ...(confirmLastRoute ? { confirmLastRoute: true } : {}) });

/** 칸 이름의 코드 목록 */
export const pgCodes = (o: PgOptions | undefined, column: string): [string, string][] => o?.codes[column] ?? [];

/** 서버 시각 문자열 ↔ datetime-local 값 */
export const toLocal = (v: unknown) => (typeof v === "string" ? v.slice(0, 16) : "");
export const toServer = (v: string) => (v ? (v.length === 16 ? `${v}:00` : v) : null);
