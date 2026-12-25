import { useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall } from "./api";

// 관리자 13 운영 설정 API (공통코드·정책값, 영업일 달력, 외부 업체). 응답은 서버 칸 이름 그대로 (IM-697 A)
export type Row = Record<string, unknown>;

function send<T>(path: string, method: string, body: unknown): Promise<T> {
  return adminCall<T>(path, { method, body: JSON.stringify(body) });
}

// ---------------------------------------------------------------- 공통코드·정책값

export type CodeGroup = {
  codeGroupId: number; codeGroupCd: string; codeGroupNm: string; codeGroupEnglishNm: string; ownerDomainCd: string;
  useYn: string; codeGroupDesc: string | null; valueCnt: number; checkColumnCnt: number; policyGroupYn: string; rowVer: number;
};
export type CodeAttr = { no: number; name: string; typeCd: string; refGroupCd: string };
export type CodeValue = {
  codeId: number; codeCd: string; codeNm: string; codeEnglishNm: string; codeDesc: string | null; sortSn: number;
  useYn: string; adminValueEditYn: string; rowVer: number;
  /** 화면에서 못 바꾸는 까닭. 바꿀 수 있으면 null (STB-127) */ editLockReasonCd?: string | null;
  /** 바꾸면 어디부터 적용되나 (CM-59 A) */ applyScopeCd?: string | null;
  attr1Val: string | null; attr2Val: string | null; attr3Val: string | null; attr4Val: string | null; attr5Val: string | null;
};
export type CodeGroupDetail = CodeGroup & {
  attrs: CodeAttr[]; values: CodeValue[]; columns: { tableNm: string; columnNm: string; checkConstraintYn: string }[];
};

export function fetchCodeGroups(ownerDomainCd: string, keyword: string): Promise<CodeGroup[]> {
  const q = new URLSearchParams();
  if (ownerDomainCd) q.set("ownerDomainCd", ownerDomainCd);
  if (keyword.trim()) q.set("keyword", keyword.trim());
  return adminCall(`/api/admin/codes/groups?${q}`);
}

export function fetchCodeGroup(groupCd: string): Promise<CodeGroupDetail> {
  return adminCall(`/api/admin/codes/groups/${encodeURIComponent(groupCd)}`);
}

export const updateCodeGroup = (g: CodeGroup, body: Row) => send<CodeGroupDetail>(`/api/admin/codes/groups/${g.codeGroupCd}`, "PUT", { ...body, rowVer: g.rowVer });
export const addCodeValue = (groupCd: string, body: Row) => send<CodeGroupDetail>(`/api/admin/codes/groups/${groupCd}/values`, "POST", body);
export const updateCodeValue = (v: CodeValue, body: Row) => send<CodeGroupDetail>(`/api/admin/codes/values/${v.codeId}`, "PUT", { ...body, rowVer: v.rowVer });
export const updatePolicy = (v: CodeValue, value: string, reason: string) => send<CodeGroupDetail>(`/api/admin/codes/policies/${v.codeId}`, "PUT", { value, rowVer: v.rowVer, reason });

/** 화면 수정 범위 (CM-19 A, IM-571 B): CHECK 그룹·정책 그룹·화면 수정 불가 값은 이름·설명·정렬만 */
export function groupLocked(g: CodeGroup): boolean {
  return g.checkColumnCnt > 0 || g.policyGroupYn === "Y";
}

/** 정책값 형식·범위 검사 (서버 PolicyKey.check와 같은 규칙, 최종 판단은 서버). 틀리면 문구 */
export function policyProblem(type: string | null, value: string, min: string | null, max: string | null): string | null {
  const v = value.trim();
  const ok = {
    TEXT: v !== "", CODE: v !== "", INTEGER: /^-?\d{1,15}$/.test(v), DECIMAL: /^-?\d{1,15}(\.\d{1,4})?$/.test(v),
    YN: v === "Y" || v === "N", DATE: /^\d{4}-\d{2}-\d{2}$/.test(v), TIME: /^\d{2}:\d{2}$/.test(v),
  }[type ?? ""];
  if (!ok) return `형식이 ${type ?? "?"}가 아닙니다.`;
  const num = type === "INTEGER" || type === "DECIMAL";
  const cmp = (a: string, b: string) => (num ? Number(a) - Number(b) : a < b ? -1 : a > b ? 1 : 0);
  if (!["INTEGER", "DECIMAL", "DATE", "TIME"].includes(type ?? "")) return null;
  if ((min && cmp(v, min) < 0) || (max && cmp(v, max) > 0)) return `허용 범위 ${min ?? ""} ~ ${max ?? ""}를 벗어납니다.`;
  return null;
}

export function useCodeRefresh() {
  const qc = useQueryClient();
  return () => Promise.all([qc.invalidateQueries({ queryKey: ["codeGroups"] }), qc.invalidateQueries({ queryKey: ["codeGroup"] })]);
}

// ---------------------------------------------------------------- 영업일 달력

export type CalendarDay = {
  calendarDt: string; businessDayYn: string; shipmentWorkYn: string; courierPickupYn: string;
  holidayNm: string | null; holidayTypeCd: string | null; updatedAt: string | null;
};

export function fetchCalendar(month: string): Promise<CalendarDay[]> {
  return adminCall(`/api/admin/business-calendar?month=${month}`);
}

export const updateCalendarDay = (d: CalendarDay, body: Row) =>
  send<CalendarDay>(`/api/admin/business-calendar/${d.calendarDt}`, "PUT", { ...body, expectUpdatedAt: d.updatedAt ?? null });

/** 화면에서 지정하는 종류 (IM-701 A, SY-21 A). 회사·택배 휴무는 법정 영업일 Y 고정 */
export const DAY_KINDS = [
  { cd: "TEMPORARY_HOLIDAY", name: "임시 공휴일", b: "N", s: "N", c: "N", hint: "세 구분 모두 쉼 (법정 기한도 늦어짐)" },
  { cd: "COMPANY_HOLIDAY", name: "회사 휴무", b: "Y", s: "N", c: "Y", hint: "출고 작업만 쉼, 법정 영업일은 그대로" },
  { cd: "COURIER_HOLIDAY", name: "택배 휴무", b: "Y", s: "Y", c: "N", hint: "택배 집화만 쉼 (예: 택배 없는 날)" },
  { cd: "", name: "평일로 되돌리기", b: "Y", s: "Y", c: "Y", hint: "세 구분 모두 일함, 이름·구분 비움" },
] as const;

/** 화면에서 고칠 수 있는 날: 내일 이후이고 주말·공휴일·대체 공휴일이 아님 (IM-701 A) */
export function dayEditable(d: CalendarDay, today: string): boolean {
  return d.calendarDt > today && !["WEEKEND", "PUBLIC_HOLIDAY", "SUBSTITUTE_HOLIDAY"].includes(d.holidayTypeCd ?? "");
}

// ---------------------------------------------------------------- 외부 업체

export type VendorOptions = { types: [string, string][]; admins: { adminUserId: number; adminNm: string; loginId: string }[] };

export function useVendorOptions() {
  return useQuery({ queryKey: ["vendorOptions"], queryFn: () => adminCall<VendorOptions>("/api/admin/external-vendors/options"), staleTime: 300_000 });
}

export function fetchVendors(typeCd: string, useYn: string): Promise<Row[]> {
  const q = new URLSearchParams();
  if (typeCd) q.set("vendorTypeCd", typeCd);
  if (useYn) q.set("useYn", useYn);
  return adminCall(`/api/admin/external-vendors?${q}`);
}

export const fetchVendor = (id: number) => adminCall<Row>(`/api/admin/external-vendors/${id}`);
export const createVendor = (body: Row) => send<Row>("/api/admin/external-vendors", "POST", body);
export const updateVendor = (v: Row, body: Row) => send<Row>(`/api/admin/external-vendors/${String(v.externalVendorId)}`, "PUT", { ...body, expectUpdatedAt: v.updatedAt ?? null });
export const vendorAction = (v: Row, action: "stop" | "resume", body: Row = {}) =>
  send<Row>(`/api/admin/external-vendors/${String(v.externalVendorId)}/${action}`, "POST", { ...body, expectUpdatedAt: v.updatedAt ?? null });

export function useVendorRefresh() {
  const qc = useQueryClient();
  return () => Promise.all([qc.invalidateQueries({ queryKey: ["vendors"] }), qc.invalidateQueries({ queryKey: ["vendor"] })]);
}
