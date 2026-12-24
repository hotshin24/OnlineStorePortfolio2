import type { MetadataRoute } from "next";
import { connection } from "next/server";
import { PUBLIC_PAGES, siteUrl } from "@/config/crawl";
import { getSitemapEntries } from "@/lib/catalog";
import { categoryHref } from "@/lib/category";
import { productHref } from "@/lib/product";

/** /sitemap.xml: 안내 쪽, 상품이 있는 분류, 지금 보이는 상품. 백엔드를 읽지 못하면 빈 목록 대신 오류(500)라 로봇이 나중에 다시 온다 */
export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  await connection();   // 빌드 때 만들지 않고 요청 때 지금 상품으로
  const { categories, styleNos } = await getSitemapEntries();
  return [...PUBLIC_PAGES, ...categories.map(categoryHref), ...styleNos.map((n) => productHref(n))].map((p) => ({ url: siteUrl + (p === "/" ? "" : p) }));
}
