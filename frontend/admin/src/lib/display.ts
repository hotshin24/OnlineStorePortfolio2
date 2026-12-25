import type { ActionView } from "./actionView";
import { adminCall } from "./api";
import { toServerTime } from "./prices";
import { useSafeAction } from "./useSafeAction";

// 관리자 기획전·공지 API (22번, 서버 com.shop.admin.api.AdminExhibitionController·AdminNoticeController, 18번).
// 고객에게는 승인되어 진행 중인 게시 버전만 나간다. visible이 그 버전이 있는지다. 할인율, 단추, 달라진 항목은 모두 서버 값이다.
type Maybe<T> = T | null | undefined;
export type DisplayKind = "exhibitions" | "notices" | "display-contents" | "home-pages";
/** 관리자 화면의 주소 */
export const DISPLAY_PATH: Record<DisplayKind, string> = { exhibitions: "/exhibitions", notices: "/notices", "display-contents": "/contents", "home-pages": "/home-pages" };
/** 기획전과 공지가 함께 가진 것 */
export type DisplayHead = {
  rowVersion: number; status: string; visible: boolean; startAt: string; endAt: Maybe<string>; rejectionReason: Maybe<string>; revocationReason: Maybe<string>; writtenByName: Maybe<string>; reviewRequestedAt: Maybe<string>;
  approvedByName: Maybe<string>; approvedAt: Maybe<string>; changedItems: Maybe<string[]>; actions: ActionView[]; history: { beforeStatus: Maybe<string>; afterStatus: string; at: string; byName: Maybe<string> }[];
};
export type ExhibitionItem = {
  styleId: number; styleColorId: Maybe<number>; pin: Maybe<number>; pinStartAt: Maybe<string>; pinEndAt: Maybe<string>; endAt: Maybe<string>; note: Maybe<string>;
  styleNo: string; styleName: string; colorName: Maybe<string>; visible: boolean; thumbnailUrl: Maybe<string>; salePriceAmt: Maybe<number>; discountRt: Maybe<number>; soldOut: Maybe<boolean>;
};
export type ExhibitionSection = {
  sectionId: number; name: string; description: Maybe<string>; pcImage: Maybe<string>; mobileImage: Maybe<string>; alt: Maybe<string>; defaultSort: string; startAt: Maybe<string>; endAt: Maybe<string>; channels: Maybe<string[]>; use: boolean; items: ExhibitionItem[];
};
export type Exhibition = DisplayHead & {
  exhibitionId: number; exhibitionNo: string; type: string; campaignId: Maybe<number>; name: string; displayName: string; summary: Maybe<string>; benefitNotice: Maybe<string>; maxDiscountRt: Maybe<number>; pcImage: Maybe<string>; mobileImage: Maybe<string>;
  channels: Maybe<string[]>; detailPage: boolean; detailPriority: Maybe<number>; sections: ExhibitionSection[]; discount: { maxRt: number; minRt: number; productCount: number; maxRtProductCount: number };
};
export type Notice = DisplayHead & { noticeId: number; type: string; title: string; body: string; topFixed: boolean; incidentNo: Maybe<string> };
type Row = { type: string; status: string; startAt: string; endAt: Maybe<string>; writtenByName: Maybe<string>; reviewRequestedAt: Maybe<string>; updatedAt: string; visible: boolean };
export type ExhibitionRow = Row & { exhibitionId: number; exhibitionNo: string; name: string; displayName: string };
export type NoticeRow = Row & { noticeId: number; title: string; topFixed: boolean };
export type DisplayPage<T> = { items: T[]; totalCnt: number; page: number; size: number };
export type Version = { version: number; startAt: string; endAt: Maybe<string>; changeReason: string; changeDetail: Maybe<string>; changedItems: Maybe<string[]>; endReason: Maybe<string>; writtenByName: Maybe<string>; approvedByName: Maybe<string>; retainUntilAt: Maybe<string> };
export type StyleHit = { styleId: number; styleNo: string; styleName: string; thumbnailUrl: Maybe<string>; colors: { styleColorId: number; colorName: string; sizes?: { skuId: number; sizeName: string }[] }[] };

const at = (kind: DisplayKind, id: number | string, tail = "") => `/api/admin/${kind}/${encodeURIComponent(id)}${tail}`;
const send = <T>(method: string, path: string, body: unknown): Promise<T> => adminCall(path, { method, body: JSON.stringify(body) });
export const fetchDisplays = <T>(kind: DisplayKind, q: URLSearchParams): Promise<DisplayPage<T>> => adminCall(`/api/admin/${kind}?${q}`);
export const fetchDisplay = <T>(kind: DisplayKind, id: string): Promise<T> => adminCall(at(kind, id));
export const fetchVersions = (kind: DisplayKind, id: string): Promise<Version[]> => adminCall(at(kind, id, "/versions"));
export const saveDisplay = <T>(kind: DisplayKind, id: string | null, body: unknown): Promise<T> => (id === null ? send("POST", `/api/admin/${kind}`, body) : send("PUT", at(kind, id), body));
export const displayCall = (kind: DisplayKind, id: string, path: string, body: unknown) => send<DisplayHead>("POST", at(kind, id, `/${path}`), body);
export const deleteDisplay = (kind: DisplayKind, id: string, rowVersion: number): Promise<void> => adminCall(`${at(kind, id)}?rowVersion=${rowVersion}`, { method: "DELETE" });
export const useDisplayAction = <R,>(fn: () => Promise<R>, onDone: (r: R) => void) => useSafeAction<undefined, R>(["display", "displays", "displayVersions"], fn, onDone);

/** 고르는 값은 메뉴마다의 경로로 읽는다. 기획전 권한만, 매거진 권한만 있는 사람이 있다 */
type PickKind = Exclude<DisplayKind, "notices">;
export type StyleSource = PickKind | "display-menus";
export const findStyles = (kind: StyleSource, keyword: string): Promise<StyleHit[]> =>
  adminCall(`/api/admin/${kind}/${kind === "home-pages" ? "targets" : "products"}?${new URLSearchParams(kind === "home-pages" ? { type: "PRODUCT", keyword } : { keyword })}`);
export const lookupStyles = (kind: PickKind, styleNos: string[]) => send<{ items: StyleHit[]; missing: string[] }>("POST", `/api/admin/${kind}/products/lookup`, { styleNos });
export const fetchCampaigns = (kind: PickKind): Promise<{ campaignId: number; name: string }[]> => adminCall(`/api/admin/${kind}/campaigns`);
export function uploadImage(kind: PickKind, file: File): Promise<{ path: string; url: string }> {
  const body = new FormData();
  body.append("image", file);
  return adminCall(`/api/admin/${kind}/images`, { method: "POST", body });
}
/** 초가 0이면 분까지만. 초가 있는 값은 그대로 두어, 다른 칸만 고쳐도 시각이 바뀌지 않게 */
export const timeText = (v: Maybe<string>) => (!v ? "" : v.length < 19 || v.slice(17, 19) === "00" ? v.slice(0, 16) : v.slice(0, 19));
export const time = (v: string) => (v ? toServerTime(v) : null);
export const orNull = (v: string) => v.trim() || null;

// ---- 기획전 쓰기: 칸은 글자로 두고 보낼 때 바꾼다. 탭과 상품의 순서는 배열의 순서다
export type ItemForm = { styleId: number; styleColorId: number | null; styleNo: string; styleName: string; colorName: string | null; pin: string; pinStartAt: string; pinEndAt: string; endAt: string; note: string };
export type SectionForm = { key: string; sectionId: number | null; name: string; description: string; pcImage: string; mobileImage: string; alt: string; defaultSort: string; startAt: string; endAt: string; channels: string[]; use: boolean; items: ItemForm[] };
export type ExhibitionForm = {
  type: string; campaignId: string; name: string; displayName: string; summary: string; benefitNotice: string; maxDiscountRt: string; pcImage: string; mobileImage: string; startAt: string; endAt: string; channels: string[]; detailPage: boolean; detailPriority: string; sections: SectionForm[];
};
export const CHANNELS = ["PC", "MOBILE_WEB", "APP"];
export const newSection = (): SectionForm => ({ key: crypto.randomUUID(), sectionId: null, name: "", description: "", pcImage: "", mobileImage: "", alt: "", defaultSort: "RECOMMEND", startAt: "", endAt: "", channels: CHANNELS, use: true, items: [] });
export const emptyExhibition = (): ExhibitionForm => ({ type: "CAMPAIGN", campaignId: "", name: "", displayName: "", summary: "", benefitNotice: "", maxDiscountRt: "", pcImage: "", mobileImage: "", startAt: "", endAt: "", channels: CHANNELS, detailPage: false, detailPriority: "0", sections: [newSection()] });
export const formOfExhibition = (d: Exhibition): ExhibitionForm => ({
  type: d.type, campaignId: d.campaignId ? String(d.campaignId) : "", name: d.name, displayName: d.displayName, summary: d.summary ?? "", benefitNotice: d.benefitNotice ?? "", maxDiscountRt: d.maxDiscountRt ? String(d.maxDiscountRt) : "", pcImage: d.pcImage ?? "", mobileImage: d.mobileImage ?? "",
  startAt: timeText(d.startAt), endAt: timeText(d.endAt), channels: d.channels ?? CHANNELS, detailPage: d.detailPage, detailPriority: String(d.detailPriority ?? 0),
  sections: d.sections.map((s) => ({
    key: String(s.sectionId), sectionId: s.sectionId, name: s.name, description: s.description ?? "", pcImage: s.pcImage ?? "", mobileImage: s.mobileImage ?? "", alt: s.alt ?? "", defaultSort: s.defaultSort, startAt: timeText(s.startAt), endAt: timeText(s.endAt), channels: s.channels ?? CHANNELS, use: s.use,
    items: s.items.map((i) => ({ styleId: i.styleId, styleColorId: i.styleColorId ?? null, styleNo: i.styleNo, styleName: i.styleName, colorName: i.colorName ?? null, pin: i.pin ? String(i.pin) : "", pinStartAt: timeText(i.pinStartAt), pinEndAt: timeText(i.pinEndAt), endAt: timeText(i.endAt), note: i.note ?? "" })),
  })),
});
export const channels = (v: string[]) => (CHANNELS.every((c) => v.includes(c)) ? null : CHANNELS.filter((c) => v.includes(c)));
/** 숨은 칸에 남은 값은 보내지 않는다 (이미지를 뺀 탭의 대체 글, 고정하지 않은 상품의 고정 기간) */
export const inputOfExhibition = (f: ExhibitionForm, rowVersion: number | null) => ({
  rowVersion, type: f.type, campaignId: f.campaignId ? Number(f.campaignId) : null, name: f.name.trim(), displayName: f.displayName.trim(), summary: orNull(f.summary), benefitNotice: orNull(f.benefitNotice), maxDiscountRt: f.maxDiscountRt.trim() ? Number(f.maxDiscountRt) : null,
  pcImage: orNull(f.pcImage), mobileImage: orNull(f.mobileImage), startAt: time(f.startAt), endAt: time(f.endAt), channels: channels(f.channels), detailPage: f.detailPage, detailPriority: f.detailPage ? Number(f.detailPriority) : null,
  sections: f.sections.map((s) => ({
    sectionId: s.sectionId, name: s.name.trim(), description: orNull(s.description), pcImage: orNull(s.pcImage), mobileImage: orNull(s.mobileImage), alt: s.pcImage ? orNull(s.alt) : null, defaultSort: s.defaultSort, startAt: time(s.startAt), endAt: time(s.endAt), channels: channels(s.channels), use: s.use,
    items: s.items.map((i) => ({ styleId: i.styleId, styleColorId: i.styleColorId, pin: i.pin.trim() ? Number(i.pin) : null, pinStartAt: i.pin.trim() ? time(i.pinStartAt) : null, pinEndAt: i.pin.trim() ? time(i.pinEndAt) : null, endAt: time(i.endAt), note: orNull(i.note) })),
  })),
});
/** 저장하기 전에 빈 칸과 숫자 모양만 본다. 규칙은 서버가 본다 */
export function blanksOfExhibition(f: ExhibitionForm): string[] {
  const out: string[] = [], need = (ok: boolean, name: string) => { if (!ok) out.push(name); };
  need(f.name.trim() !== "", "관리 이름");
  need(f.displayName.trim() !== "", "고객에게 보일 이름");
  need(f.startAt !== "", "시작");
  need(f.maxDiscountRt.trim() === "" || /^\d{1,3}(\.\d)?$/.test(f.maxDiscountRt.trim()), "최대 할인율 문구");
  need(!f.pcImage === !f.mobileImage, "대표 이미지(PC와 모바일을 함께)");
  need(f.channels.length > 0, "보일 채널");
  need(!f.detailPage || /^\d{1,4}$/.test(f.detailPriority.trim()), "상품 상세에 보일 순서");
  f.sections.forEach((s, n) => {
    const tab = `탭 ${n + 1}의 `;
    need(s.name.trim() !== "", tab + "이름");
    need(!s.pcImage === !s.mobileImage, tab + "이미지(PC와 모바일을 함께)");
    need(!s.pcImage || s.alt.trim() !== "", tab + "이미지 설명");
    need(s.channels.length > 0, tab + "채널");
    need(s.items.every((i) => i.pin.trim() === "" || /^[1-9]\d{0,2}$/.test(i.pin.trim())), tab + "고정 순서");
  });
  return out;
}
/** 목록의 한 줄을 다른 자리로 */
export function moved<T>(list: T[], from: number, to: number): T[] {
  const out = [...list], [x] = out.splice(from, 1);
  out.splice(Math.max(0, Math.min(out.length, to)), 0, x);
  return out;
}
