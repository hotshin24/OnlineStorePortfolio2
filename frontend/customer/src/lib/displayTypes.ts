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
export type DisplayPage<T> = { items: T[]; nextCursor: string | null; totalCount: number | null };

/** 기간. 끝이 자정이면 그날은 이미 닫힌 날이라 전날을 마지막 날로 보인다 */
export function period(e: Pick<Exhibition, "startAt" | "endAt">): string {
  if (!e.endAt) return `From ${day(e.startAt)}`;
  const midnight = /T00:00(:00)?$/.test(e.endAt);
  const last = midnight ? new Date(Date.parse(`${e.endAt.slice(0, 10)}T00:00:00Z`) - 86_400_000).toISOString() : e.endAt;
  return `${day(e.startAt)} – ${day(last)}`;
}
