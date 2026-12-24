import { expect, type APIRequestContext } from "@playwright/test";

type Offer = { price: string; priceCurrency: string; availability: string; url: string; priceValidUntil?: string };
export type LdProduct = { "@type": string; name: string; sku: string; description?: string; brand?: { name: string }; color: string; size: string; image?: string[]; offers: Offer };
/** 로그인도 스크립트 실행도 없이 HTML만 받아 읽는다 (검색 로봇·외부 AI가 보는 것) */
export async function crawl(rq: APIRequestContext, url: string, userAgent = "Mozilla/5.0 (compatible; GPTBot/1.2)") {
  const res = await rq.get(url, { headers: { "User-Agent": userAgent, Cookie: "" } });
  const html = await res.text();
  const ld = [...html.matchAll(/<script type="application\/ld\+json">(.*?)<\/script>/gs)].map((m) => JSON.parse(m[1]));
  expect(ld.length).toBeLessThanOrEqual(1);
  const top = ld[0];
  const products: LdProduct[] = !top ? [] : top["@type"] === "ProductGroup" ? top.hasVariant : [top];
  return { status: res.status(), headers: res.headers(), html, top, products, noindex: /<meta name="robots" content="noindex/.test(html) || /noindex/.test(res.headers()["x-robots-tag"] ?? "") };
}
export const locs = (xml: string) => [...xml.matchAll(/<loc>(.*?)<\/loc>/g)].map((m) => m[1]);
/** robots.txt의 Disallow가 이 경로를 막는지 (앞부분 일치) */
export const blocked = (robots: string, path: string) => [...robots.matchAll(/^Disallow: (.+)$/gm)].some((m) => path.startsWith(m[1].trim()));
