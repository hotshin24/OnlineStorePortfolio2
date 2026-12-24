import type { MetadataRoute } from "next";
import { PRIVATE_PATHS, siteUrl } from "@/config/crawl";

/** /robots.txt: 모든 로봇(외부 AI 포함)에 상품·분류·안내 쪽을 열고 개인 화면과 API는 뺀다. 관리자 주소는 적지 않는다(적으면 위치를 알려 준다) */
export default function robots(): MetadataRoute.Robots {
  return { rules: { userAgent: "*", allow: "/", disallow: [...PRIVATE_PATHS, "/api/"] }, sitemap: `${siteUrl}/sitemap.xml` };
}
