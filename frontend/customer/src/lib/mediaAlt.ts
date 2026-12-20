import type { DetailMedia } from "@/lib/product";

// 상품 사진 대체 문구 (웹접근성 점검): 관리자가 넣은 대체 문구가 있으면 그것, 없으면 상품명 + 컬러 + 사진 종류.
// 예: "Wide Sleeve Blazer In Black, model wearing". 상품명에 이미 컬러가 붙어 있으면 컬러를 다시 붙이지 않는다.
const TYPE_LABEL: Record<string, string> = {
  MAIN: "product shot",
  THUMBNAIL: "product shot",
  WEARING: "model wearing",
  DETAIL: "detail",
  FABRIC_CLOSEUP: "fabric close-up",
  SWATCH: "colour swatch",
};

export function mediaAlt(m: DetailMedia, productName: string, colorName?: string): string {
  const own = m.alternativeTextCn?.trim();
  if (own) return own;
  const withColor =
    colorName && !productName.toLowerCase().endsWith(colorName.toLowerCase()) ? `${productName} in ${colorName}` : productName;
  const kind = (m.mediaTypeCd && TYPE_LABEL[m.mediaTypeCd]) ?? "image";
  return `${withColor}, ${kind}`;
}
