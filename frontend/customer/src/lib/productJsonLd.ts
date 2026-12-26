import { mediaSrc } from "@/config/site";
import { siteUrl } from "@/config/crawl";
import { productHref, type DetailColor, type DetailSku, type ProductDetailData } from "./product";

// 상품 구조화 데이터 (schema.org, AI-93 A). 화면을 그린 것과 같은 상세 응답에서만 만든다: 따로 조회하거나 계산하지 않는다.
// 사이즈마다 값과 재고가 다를 수 있어 SKU 하나 = Product + Offer 하나, 여럿이면 ProductGroup으로 묶는다.

const abs = (path: string) => siteUrl + path;

/** 실제로 구매할 수 있을 때만 InStock. 품절 알림을 위한 사이즈 선택은 재고와 무관하다. 판매 기간이 끝난 상품은 쪽은 남으므로(PC-45 A) Discontinued */
function availability(c: DetailColor, k: DetailSku): string {
  if (k.purchasable && c.preorderYn !== "Y") return "https://schema.org/InStock";
  return k.saleState === "ENDED" ? "https://schema.org/Discontinued" : "https://schema.org/OutOfStock";
}

/** 사진이 아직 없는 컬러는 칸을 뺀다 (다른 컬러 사진을 대신 넣지 않음) */
function images(p: ProductDetailData, colorId?: number): string[] | undefined {
  const rank: Record<string, number> = { THUMBNAIL: 0, MAIN: 1, WEARING: 2, DETAIL: 3 };
  const urls = (p.media ?? [])
    .filter((m) => m.mediaKindCd !== "VIDEO" && m.mediaTypeCd! in rank && m.mediaUrl && (colorId == null || m.styleColorId == null || m.styleColorId === colorId))
    .sort((a, b) => rank[a.mediaTypeCd!] - rank[b.mediaTypeCd!])
    .slice(0, 5)
    .map((m) => new URL(mediaSrc(m.mediaUrl)!, siteUrl).href);
  return urls.length ? urls : undefined;
}

export function productJsonLd(p: ProductDetailData): object {
  const url = abs(productHref(p.styleNo!));
  const base = {
    name: p.styleNm,
    description: p.summaryDesc ?? p.metaDescription ?? undefined,
    brand: p.brandNm ? { "@type": "Brand", name: p.brandNm } : undefined,
  };
  const variants = (p.colors ?? []).flatMap((c) =>
    (c.skus ?? []).filter((k) => k.salePriceAmt != null).map((k) => ({
      "@type": "Product",
      ...base,
      name: `${p.styleNm} - ${c.colorDisplayNm} / ${k.sizeCd}`,
      sku: `${p.styleNo}-${c.colorCd}-${k.sizeCd}`,
      color: c.colorDisplayNm,
      size: k.sizeCd,
      image: images(p, c.styleColorId),
      offers: {
        "@type": "Offer",
        url: abs(productHref(p.styleNo!, c.colorCd)),
        price: String(k.salePriceAmt),
        priceCurrency: "KRW",
        availability: availability(c, k),
        itemCondition: "https://schema.org/NewCondition",
        priceValidUntil: c.priceApplyEndAt?.slice(0, 10),
      },
    })),
  );
  const context = { "@context": "https://schema.org" };
  if (variants.length === 1) return { ...context, ...variants[0], name: p.styleNm };
  return { ...context, "@type": "ProductGroup", ...base, url, productGroupID: p.styleNo, image: images(p), variesBy: ["https://schema.org/color", "https://schema.org/size"], hasVariant: variants };
}
