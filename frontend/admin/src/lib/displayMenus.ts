import { adminCall } from "./api";
import { orNull, time, timeText } from "./display";
import { useSafeAction } from "./useSafeAction";

// 고객 메뉴 API (22번, 서버 com.shop.admin.api.AdminDisplayMenuController, 18번). 승인 없이 바로 바뀐다. 상품 수는 서버 값이다.
type Maybe<T> = T | null | undefined;
export type MenuRow = { menuId: number; path: string; parentPath: Maybe<string>; level: number; name: string; nameEn: string; sort: number; used: boolean; rowVersion: number; liveRuleCnt: number; productCnt: number };
export type MenuRule = { type: string; inclusion: string; targetId: Maybe<number>; gender: Maybe<string>; targetName: Maybe<string>; startAt: Maybe<string>; endAt: Maybe<string>; on: boolean; live: boolean; reason: Maybe<string>; registeredByName: Maybe<string> };
export type MenuItem = { styleId: number; styleNo: string; styleName: string; inclusion: string; pin: Maybe<number>; pinStartAt: Maybe<string>; pinEndAt: Maybe<string>; endAt: Maybe<string>; reason: Maybe<string>; visible: boolean };
export type MenuDetail = Omit<MenuRow, "liveRuleCnt"> & {
  defaultSort: string; statusChangedAt: Maybe<string>; stopReason: Maybe<string>; stopDetail: Maybe<string>; successorId: Maybe<number>; successorPath: Maybe<string>; redirectPath: Maybe<string>;
  responsibleAdminUserId: Maybe<number>; responsibleAdminName: Maybe<string>; rules: MenuRule[]; items: MenuItem[];
};
type Option = { id: number; name: string };
export type MenuOptions = { categories: (Option & { path: string; level: string })[]; brands: (Option & { parentId: Maybe<number> })[]; seasons: Option[]; admins: Option[] };
const BASE = "/api/admin/display-menus";
export const fetchMenus = (): Promise<MenuRow[]> => adminCall(BASE);
export const fetchMenu = (id: string): Promise<MenuDetail> => adminCall(`${BASE}/${id}`);
export const fetchMenuOptions = (): Promise<MenuOptions> => adminCall(`${BASE}/options`);
export const previewRules = (id: number, rules: RuleForm[]): Promise<{ productCnt: number; styleNos: string[] }> => adminCall(`${BASE}/${id}/rules/preview`, { method: "POST", body: JSON.stringify({ rules: rules.map(inputOfRule) }) });
type Send = { method: "POST" | "PUT"; tail?: string; body: unknown };
export const useMenuAction = (onDone: (d: MenuDetail) => void) => useSafeAction<Send, MenuDetail>(["displayMenus", "displayMenu"], (x) => adminCall(BASE + (x.tail ?? ""), { method: x.method, body: JSON.stringify(x.body) }), onDone);

export type RuleForm = { key: string; type: string; inclusion: string; target: string; startAt: string; endAt: string; on: boolean; reason: string };
export const newRule = (): RuleForm => ({ key: crypto.randomUUID(), type: "CATEGORY", inclusion: "INCLUDE", target: "", startAt: "", endAt: "", on: true, reason: "" });
export const formOfRule = (r: MenuRule, n: number): RuleForm => ({ key: `r${n}`, type: r.type, inclusion: r.inclusion, target: r.gender ?? String(r.targetId ?? ""), startAt: timeText(r.startAt), endAt: timeText(r.endAt), on: r.on, reason: r.reason ?? "" });
export const inputOfRule = (r: RuleForm) => ({ type: r.type, inclusion: r.inclusion, targetId: r.type === "GENDER" ? null : Number(r.target), gender: r.type === "GENDER" ? r.target : null, startAt: time(r.startAt), endAt: time(r.endAt), on: r.on, reason: orNull(r.reason) });

export type MenuItemForm = { styleId: number; styleNo: string; styleName: string; inclusion: string; pin: string; pinStartAt: string; pinEndAt: string; endAt: string; reason: string };
export const formOfMenuItem = (i: MenuItem): MenuItemForm => ({ styleId: i.styleId, styleNo: i.styleNo, styleName: i.styleName, inclusion: i.inclusion, pin: i.pin ? String(i.pin) : "", pinStartAt: timeText(i.pinStartAt), pinEndAt: timeText(i.pinEndAt), endAt: timeText(i.endAt), reason: i.reason ?? "" });
export const inputOfMenuItem = (i: MenuItemForm) => { const pin = i.inclusion === "INCLUDE" && i.pin.trim() ? Number(i.pin) : null; return { styleId: i.styleId, inclusion: i.inclusion, pin, pinStartAt: pin ? time(i.pinStartAt) : null, pinEndAt: pin ? time(i.pinEndAt) : null, endAt: time(i.endAt), reason: orNull(i.reason) }; };
