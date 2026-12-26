import { label, HOME_SECTION } from "../config/codes";
import { adminCall } from "./api";
import { CHANNELS, channels, orNull, time, timeText, type DisplayHead } from "./display";

// 메인 화면 편성 API (22번, 서버 com.shop.admin.api.AdminHomePageController, 18번). 판 하나가 메인 화면 전체다.
type Maybe<T> = T | null | undefined;
export type HomeItem = {
  styleId: Maybe<number>; styleColorId: Maybe<number>; exhibitionId: Maybe<number>; contentId: Maybe<number>; menuId: Maybe<number>; url: Maybe<string>; targetNo: Maybe<string>; targetName: Maybe<string>; colorName: Maybe<string>;
  title: Maybe<string>; text: Maybe<string>; button: Maybe<string>; pcImage: Maybe<string>; mobileImage: Maybe<string>; alt: Maybe<string>; startAt: Maybe<string>; endAt: Maybe<string>;
};
export type HomeSection = {
  type: string; layout: Maybe<string>; title: Maybe<string>; text: Maybe<string>; moreUrl: Maybe<string>; menuId: Maybe<number>; gender: Maybe<string>; limit: Maybe<number>; startAt: Maybe<string>; endAt: Maybe<string>; channels: Maybe<string[]>; items: HomeItem[];
};
export type HomePage = Omit<DisplayHead, "startAt"> & {
  pageId: number; version: number; name: string; previousPageId: Maybe<number>; changeReason: Maybe<string>; metaTitle: Maybe<string>; metaDescription: Maybe<string>; shareImage: Maybe<string>; startAt: Maybe<string>; missing: string[]; sections: HomeSection[];
};
export type HomePageRow = { pageId: number; version: number; name: string; changeReason: Maybe<string>; status: string; startAt: Maybe<string>; endAt: Maybe<string>; writtenByName: Maybe<string>; updatedAt: string; visible: boolean };
/** 고객에게 나가는 모양 그대로 (HomeQueryService.Home) */
export type HomeView = {
  sections: {
    kind: string; layout?: string; title?: string; text?: string; moreHref?: string;
    banners?: { title: Maybe<string>; text: Maybe<string>; pcImageUrl: Maybe<string>; mobileImageUrl: Maybe<string>; alt: Maybe<string>; href: Maybe<string>; ctaLabel: Maybe<string> }[];
    products?: { styleId: number; styleNo: string; styleNm: string; salePriceAmt: Maybe<number>; thumbnailUrl: Maybe<string>; soldOut: boolean; featuredStyleColorId: Maybe<number>; colors: { styleColorId: number; colorDisplayNm: string; thumbnailUrl: Maybe<string> }[] }[];
    exhibitions?: { exhibitionNo: string; name: string; summary: Maybe<string>; pcImageUrl: Maybe<string>; mobileImageUrl: Maybe<string> }[];
  }[];
};
export const HOME = "/api/admin/home-pages";
export const copyHomePage = (copyOf: number | null): Promise<HomePage> => adminCall(HOME, { method: "POST", body: JSON.stringify({ copyOf }) });
export const fetchHomeView = (id: string, channel: string, at: string): Promise<HomeView> => adminCall(`${HOME}/${id}/preview?${new URLSearchParams({ channel, ...(at ? { at: time(at)! } : {}) })}`);
export const findTargets = (type: "EXHIBITION" | "CONTENT", keyword: string): Promise<{ exhibitionId?: number; exhibitionNo?: string; displayName?: string; contentId?: number; contentNo?: string; title?: string; status: string }[]> =>
  adminCall(`${HOME}/targets?${new URLSearchParams({ type, keyword })}`);

// ---- 쓰기: 칸은 글자로 두고 보낼 때 바꾼다. 차례는 배열의 순서다
export type HomeItemForm = { key: string; target: string; styleId: number | null; styleColorId: number | null; refId: number | null; url: string; name: string; title: string; text: string; button: string; pcImage: string; mobileImage: string; alt: string; startAt: string; endAt: string };
export type HomeSectionForm = { key: string; type: string; layout: string; title: string; text: string; moreUrl: string; menuId: string; gender: string; limit: string; startAt: string; endAt: string; channels: string[]; items: HomeItemForm[] };
export type HomeForm = { name: string; changeReason: string; metaTitle: string; metaDescription: string; shareImage: string; startAt: string; endAt: string; sections: HomeSectionForm[] };
export const newItem = (target: string): HomeItemForm => ({ key: crypto.randomUUID(), target, styleId: null, styleColorId: null, refId: null, url: "", name: "", title: "", text: "", button: "", pcImage: "", mobileImage: "", alt: "", startAt: "", endAt: "" });
export const newHomeSection = (type: string): HomeSectionForm => ({ key: crypto.randomUUID(), type, layout: "HERO", title: "", text: "", moreUrl: "", menuId: "", gender: "", limit: "12", startAt: "", endAt: "", channels: CHANNELS, items: [] });
export const targetOf = (i: HomeItem) => (i.styleId != null ? "PRODUCT" : i.exhibitionId != null ? "EXHIBITION" : i.contentId != null ? "CONTENT" : i.menuId != null ? "MENU" : "URL");
export const nameOf = (i: HomeItem) => i.url ?? [i.targetName, i.targetNo, i.colorName].filter(Boolean).join(" · ");
export const formOfHome = (d: HomePage): HomeForm => ({
  name: d.name, changeReason: d.changeReason ?? "", metaTitle: d.metaTitle ?? "", metaDescription: d.metaDescription ?? "", shareImage: d.shareImage ?? "", startAt: timeText(d.startAt), endAt: timeText(d.endAt),
  sections: d.sections.map((s, n) => ({
    key: `s${n}`, type: s.type, layout: s.layout ?? "HERO", title: s.title ?? "", text: s.text ?? "", moreUrl: s.moreUrl ?? "", menuId: s.menuId ? String(s.menuId) : "", gender: s.gender ?? "", limit: String(s.limit ?? 12), startAt: timeText(s.startAt), endAt: timeText(s.endAt), channels: s.channels ?? CHANNELS,
    items: s.items.map((i, k) => ({
      key: `s${n}i${k}`, target: targetOf(i), styleId: i.styleId ?? null, styleColorId: i.styleColorId ?? null, refId: i.exhibitionId ?? i.contentId ?? i.menuId ?? null, url: i.url ?? "", name: i.url ? "" : nameOf(i),
      title: i.title ?? "", text: i.text ?? "", button: i.button ?? "", pcImage: i.pcImage ?? "", mobileImage: i.mobileImage ?? "", alt: i.alt ?? "", startAt: timeText(i.startAt), endAt: timeText(i.endAt),
    })),
  })),
});
export const inputOfHome = (f: HomeForm, rowVersion: number | null) => ({
  rowVersion, name: f.name.trim(), changeReason: orNull(f.changeReason), metaTitle: orNull(f.metaTitle), metaDescription: orNull(f.metaDescription), shareImage: orNull(f.shareImage), startAt: time(f.startAt), endAt: time(f.endAt),
  sections: f.sections.map((s) => {
    const auto = s.type === "AUTO";
    return {
      type: s.type, layout: s.type === "BANNER" ? s.layout : null, title: orNull(s.title), text: orNull(s.text), moreUrl: orNull(s.moreUrl), menuId: auto && s.menuId ? Number(s.menuId) : null, gender: auto ? orNull(s.gender) : null, limit: auto ? Number(s.limit) : null,
      startAt: time(s.startAt), endAt: time(s.endAt), channels: channels(s.channels),
      items: s.items.map((i) => {
        const id = (t: string) => (i.target === t ? i.refId : null), photo = i.pcImage || i.mobileImage;
        return {
          styleId: i.target === "PRODUCT" ? i.styleId : null, styleColorId: i.target === "PRODUCT" ? i.styleColorId : null, exhibitionId: id("EXHIBITION"), contentId: id("CONTENT"), menuId: id("MENU"), url: i.target === "URL" ? orNull(i.url) : null,
          title: orNull(i.title), text: orNull(i.text), button: orNull(i.button), pcImage: orNull(i.pcImage), mobileImage: orNull(i.mobileImage), alt: photo ? orNull(i.alt) : null, startAt: time(i.startAt), endAt: time(i.endAt),
        };
      }),
    };
  }),
});
/** 칸의 이름. 화면의 구역 제목과 알림이 같은 말을 쓴다 */
export const sectionName = (n: number, type: string) => `구역 ${n + 1} ${label(HOME_SECTION, type)}`;
/** 저장하지 못하게 하는 것만 본다. 빈 구역과 시작 시각은 검수를 요청할 때 서버가 알려 준다 */
export function wrongOfHome(f: HomeForm): string[] {
  const out: string[] = [], need = (ok: boolean, name: string) => { if (!ok) out.push(name); };
  const period = (x: { startAt: string; endAt: string }, name: string) => need(!x.endAt || (x.startAt !== "" && x.startAt < x.endAt), `${name} 기간(시작보다 늦은 종료)`);
  need(f.name.trim() !== "", "이름");
  period(f, "판의");
  // HomePageService는 ContentService.image와 같은 업로드 경로만 저장한다.
  const image = (path: string, name: string, required = false) => {
    need(path === "" ? !required : /^contents\/[0-9a-f]{2}\/[0-9a-f]{32}-[0-9]{1,5}x[0-9]{1,5}\.jpg$/.test(path), `${name}(올린 사진을 골라 주세요)`);
  };
  image(f.shareImage, "공유 사진");
  f.sections.forEach((s, n) => {
    const at = sectionName(n, s.type);
    need(s.type !== "TEXT" || s.text.trim() !== "", `${at}의 글`);
    need(!s.moreUrl.trim() || /^\/([A-Za-z0-9?#_-]\S*)?$/.test(s.moreUrl.trim()), `${at}의 전체 보기 주소(/로 시작)`);
    need(s.type !== "AUTO" || (/^\d{1,2}$/.test(s.limit) && Number(s.limit) >= 1 && Number(s.limit) <= 40), `${at}의 개수(1~40)`);
    need(s.channels.length > 0, `${at}의 채널`);
    period(s, `${at}의`);
    s.items.forEach((i, k) => {
      const cell = `${at}의 칸 ${k + 1}`;
      need(i.target === "URL" ? /^(\/([A-Za-z0-9?#_-]\S*)?|https:\/\/\S+)$/.test(i.url.trim()) : i.target === "PRODUCT" ? i.styleId !== null : i.refId !== null, `${cell}이 여는 곳`);
      image(i.pcImage, `${cell}의 PC 사진`, s.type === "BANNER");
      image(i.mobileImage, `${cell}의 모바일 사진`, s.type === "BANNER");
      need(!(i.pcImage || i.mobileImage) || i.alt.trim() !== "", `${cell}의 사진 설명`);
      period(i, cell);
    });
  });
  return out;
}
/** 서버가 준 모자란 칸을 사람이 읽는 말로 */
export function missingText(key: string, sections: { type: string }[]): string {
  const m = /^sections\.(\d+)\.items$/.exec(key);
  if (m) { const n = Number(m[1]); return `${sectionName(n, sections[n]?.type ?? "")}의 칸`; }
  return ({ startAt: "시작 시각", changeReason: "바꾼 내용과 까닭", sections: "구역" } as Record<string, string>)[key] ?? key;
}
