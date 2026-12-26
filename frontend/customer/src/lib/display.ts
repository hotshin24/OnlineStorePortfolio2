import "server-only";
import { connection } from "next/server";
import { cacheLife } from "next/cache";
import { EXHIBITIONS_ENABLED } from "@/config/display";
import { STORIES_ENABLED } from "@/config/stories";
import { BackendError } from "./catalog";
import type { SalesChannel } from "./channel";
import type { DisplayPage, Exhibition, ExhibitionDetail, FeaturedPage, Home, Notice, NoticeDetail, Relations, Story, StoryDetail, StoryPage } from "./displayTypes";

// 기획전과 공지를 서버가 읽는다. 게시 승인과 기간은 백엔드가 판단하고, 보이지 않는 것은 까닭 없이 404다.
// 긴급 숨김이 곧바로 보여야 한다. 상품과 같은 "seconds"는 뜸하게 열리는 쪽에서 숨긴 글이 60초까지 남을 수 있어, 5초가 지나면 저장한 것을 버리고 새로 읽는다.
async function read<T>(path: string, channel: SalesChannel): Promise<T | null> {
  "use cache";
  cacheLife({ stale: 30, revalidate: 1, expire: 5 });
  const res = await fetch(`${process.env.BACKEND_URL ?? "http://localhost:8089"}/api${path}`, { headers: { "X-Sales-Channel": channel } });
  if (res.status === 404) return null;
  if (!res.ok) throw new BackendError(`${path} ${res.status}`);
  return (await res.json()) as T;
}
const must = async <T>(path: string, channel: SalesChannel): Promise<T> => {
  const v = await read<T>(path, channel);
  if (v === null) throw new BackendError(`${path} 404`);
  return v;
};

export const getExhibitions = (ch: SalesChannel) => must<DisplayPage<Exhibition>>("/exhibitions?size=12", ch);
export const getExhibition = (ch: SalesChannel, no: string) => read<ExhibitionDetail>(`/exhibitions/${no}`, ch);
export const getSectionProducts = (ch: SalesChannel, no: string, sectionId: number, sort: string | null, size: number) =>
  read<FeaturedPage>(`/exhibitions/${no}/sections/${sectionId}/products?size=${size}${sort ? `&sort=${sort}` : ""}`, ch);
export const getNotices = (ch: SalesChannel) => must<DisplayPage<Notice>>("/notices?size=20", ch);
export const getNotice = (ch: SalesChannel, id: string) => read<NoticeDetail>(`/notices/${id}`, ch);

/** 곁들이는 것(메뉴, 상세의 링크, 유출 공지 띠): 읽지 못하면 없는 것으로 보고 쪽은 그대로 */
const quiet = async <T>(v: Promise<T | null>, none: T): Promise<T> => {
  const settled = v.catch(() => null);
  await connection();
  return (await settled) ?? none;
};
export const hasExhibitions = async (ch: SalesChannel) => EXHIBITIONS_ENABLED && (await quiet(read<DisplayPage<Exhibition>>("/exhibitions?size=12", ch), { items: [], nextCursor: null, totalCount: 0 })).items.length > 0;
export const getProductExhibitions = (ch: SalesChannel, styleNo: string) => quiet(read<{ exhibitionNo: string; name: string }[]>(`/products/${encodeURIComponent(styleNo)}/exhibitions`, ch), []);
export const getImportantNotices = (ch: SalesChannel) => quiet(read<{ noticeId: number; title: string }[]>("/notices/important", ch), []);

export const getStories = (ch: SalesChannel, type: string | null) => must<StoryPage>(`/stories?size=12${type ? `&type=${type}` : ""}`, ch);
export const getStory = (ch: SalesChannel, no: string) => read<StoryDetail>(`/stories/${no}`, ch);
export const hasStories = async (ch: SalesChannel) => STORIES_ENABLED && (await quiet(read<StoryPage>("/stories?size=12", ch), { items: [], nextCursor: null, totalCount: 0, types: [] })).items.length > 0;
export const getProductStories = (ch: SalesChannel, styleNo: string) => quiet(read<Pick<Story, "contentNo" | "title" | "imageUrl">[]>(`/products/${encodeURIComponent(styleNo)}/stories`, ch), []);
export const getRelations = (ch: SalesChannel, styleNo: string) => quiet(read<Relations>(`/products/${encodeURIComponent(styleNo)}/related`, ch), {});

/** 담당자가 짠 메인. 없거나 읽지 못하면 null (고객 앱에 고정된 메인을 보인다). 모르는 구역은 건너뛴다 */
const HOME_KINDS = ["BANNER", "PRODUCTS", "NEW_IN", "EXHIBITIONS", "TEXT"];
export async function getHome(ch: SalesChannel): Promise<Home | null> {
  const home = await quiet(read<Home>("/home", ch), { version: null, sections: [] });
  const sections = home.sections.filter((s) => HOME_KINDS.includes(s.kind));
  return sections.length ? { ...home, sections } : null;
}
/** 옛 전시 메뉴 주소의 새 주소 */
export const getMenuRedirect = async (ch: SalesChannel, path: string) => (await quiet(read<{ path?: string | null }>(`/menus/redirect?path=${encodeURIComponent(path)}`, ch), { path: "" })).path || null;
