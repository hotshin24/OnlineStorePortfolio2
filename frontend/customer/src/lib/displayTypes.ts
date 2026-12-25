import { day } from "@/lib/day";
import type { ProductCardData, ProductPage } from "@/lib/product";

// 기획전과 공지의 모양 (3차, 29번_API계약_초안.md 4·5장, 18번이 그대로 쓰기로 함). 서버와 브라우저가 함께 쓴다.
export type Exhibition = { exhibitionNo: string; type: string; name: string; summary: string | null; pcImageUrl: string | null; mobileImageUrl: string | null; startAt: string; endAt: string | null };
export type ExhibitionSection = { sectionId: number; name: string; description: string | null; pcImageUrl: string | null; mobileImageUrl: string | null; alt: string | null; defaultSort: string; productCount: number };
export type ExhibitionDetail = Exhibition & { benefitNotice: string | null; maxDiscountRt: number | null; sections: ExhibitionSection[] };
/** 담당자가 컬러를 정해 넣은 상품은 그 컬러가 먼저 골라진다. 같은 스타일이 컬러마다 따로 올 수 있다 */
export type FeaturedCard = ProductCardData & { featuredStyleColorId?: number | null };
export type FeaturedPage = Omit<ProductPage, "items"> & { items?: FeaturedCard[] };
export type Notice = { noticeId: number; type: string; title: string; topFixed: boolean; postedAt: string };
export type NoticeDetail = Notice & { body: string; version: number; updatedAt: string | null };
/** 메인의 구역 (M1, 18번 01_API계약.md). 서버가 준 차례대로. 값이 없는 칸은 오지 않는다. 배너는 한 구역에 여럿일 수 있다 */
type Head = { title?: string; text?: string; moreHref?: string };
export type HomeBanner = { title?: string; text?: string; pcImageUrl: string; mobileImageUrl: string; alt?: string; href?: string; ctaLabel?: string };
export type HomeSection = (Head & { kind: "BANNER"; layout: string; banners: HomeBanner[] }) | (Head & { kind: "PRODUCTS" | "NEW_IN"; products: FeaturedCard[] }) | (Head & { kind: "EXHIBITIONS"; exhibitions: Exhibition[] }) | (Head & { kind: "TEXT" });
export type Home = { version: number | null; metaTitle?: string; metaDescription?: string; shareImageUrl?: string; sections: HomeSection[] };
/** 컬러마다 담당자가 고른 어울리는 상품. 순서는 담당자가 정한 그대로, 품절은 서버가 맨 뒤로 */
/** 담당자가 고른 연관 상품 (18번 01_API계약.md 5장). 열쇠는 보고 있는 컬러의 코드. title이 없으면 유형의 기본 말 */
export type Relation = { type: string; title?: string | null; colorCd?: string | null; product: ProductCardData };
export type Relations = Record<string, Relation[]>;
/** disclosure: 경제적 대가를 받은 글의 표시 문구. 담당자가 쓴 그대로 */
export type Story = { contentNo: string; type: string; title: string; summary: string | null; imageUrl: string | null; disclosure: string | null; postedAt: string };
export type StoryPage = DisplayPage<Story> & { types: string[] };
/** x, y: 사진 왼쪽 위에서 잰 비율(0~100%). 사진의 크기와 상관없다. 이름과 가격은 products의 같은 컬러에서 읽는다 */
export type StoryTag = { styleColorId: number; x: number; y: number; wornSize: string | null; similarStyleNo?: string | null };
export type StoryImage = { url: string; width: number; height: number; alt: string; caption: string | null; tags: StoryTag[] };
export type StoryBlock = { kind: "PRODUCTS"; styleColorIds: number[] } | { kind: "TEXT" | "HEADING"; text: string } | { kind: "IMAGE"; images: [StoryImage] } | { kind: "PAIR"; images: [StoryImage, StoryImage] };
export type StoryProduct = FeaturedCard & { wornSize: string | null };
export type StoryDetail = Story & { blocks: StoryBlock[]; products: StoryProduct[] };
export type DisplayPage<T> = { items: T[]; nextCursor: string | null; totalCount: number | null };

/** 기간. 끝이 자정이면 그날은 이미 닫힌 날이라 전날을 마지막 날로 보인다 */
export function period(e: Pick<Exhibition, "startAt" | "endAt">): string {
  if (!e.endAt) return `From ${day(e.startAt)}`;
  const midnight = /T00:00(:00)?$/.test(e.endAt);
  const last = midnight ? new Date(Date.parse(`${e.endAt.slice(0, 10)}T00:00:00Z`) - 86_400_000).toISOString() : e.endAt;
  return `${day(e.startAt)} – ${day(last)}`;
}
