// 고객 앱 설정 한 곳 (구현 IM-345 B 영문, IM-349 A 푸터 사업자 정보). 사업자 정보는 포트폴리오용 데모 값이다.
export const site = {
  name: "MONOWAVE",
  copyright: "© 2026 MONOWAVE",
  // 전자상거래법 10조: 상호, 대표자, 주소, 사업자등록번호, 통신판매업 신고번호, 연락처
  business: [
    { label: "Company", value: "MONOWAVE Co., Ltd. (demo)" },
    { label: "CEO", value: "Hana Lee" },
    { label: "Address", value: "123 Teheran-ro, Gangnam-gu, Seoul, Korea" },
    { label: "Business Reg. No.", value: "000-00-00000" },
    { label: "Mail-order Reg. No.", value: "2026-Seoul Gangnam-0000" },
    { label: "Customer Service", value: "1588-0000 (Weekdays 10:00–17:00)" },
  ],
  // 포트폴리오 안내문 (시안 푸터 맨 아래 두 줄, 사용자 지시 2026-12-13)
  notice: [
    "This is a non-commercial web publishing portfolio for educational purposes. Not affiliated with JW Anderson. No real payments or personal data are collected.",
    "본 사이트는 학습용 포트폴리오이며 실제 결제·개인정보 수집이 이루어지지 않습니다.",
  ],
  customerService: [
    { label: "Track Your Order", href: "/account/orders" },
    { label: "Shipping & Returns", href: "/shipping-returns" },
    { label: "Contact", href: "/customer-service" },
  ],
  // Follow us on (시안 푸터 넷째 열): 만든 사람 링크
  follow: [
    { label: "GitHub", href: "https://github.com/hotshin24" },
    { label: "Project Repository", href: "https://github.com/hotshin24/OnlineStorePortfolio2" },
    { label: "Publishing Portfolio", href: "https://hotshin24.github.io/jw-anderson/" },
  ],
  legal: [
    { label: "Terms & Conditions", href: "/terms" },
    { label: "Privacy Policy", href: "/privacy" },
  ],
} as const;

// 메가 메뉴 타일 (시안 헤더의 부서별 이미지 2장, IM-336 A). 이미지는 데모 시드가 로컬 미디어 폴더에 복사한다(저장소에 없음, IM-338 A).
// 없는 대분류는 타일 없이 보인다. 첫 타일은 신상품순, 둘째는 그 분류 전체.
export const navTiles: Record<string, [string, string] | undefined> = {
  OUTER: ["editorial/index_category_mens_01.webp", "editorial/index_category_womens_01.webp"],
  TOP: ["editorial/listPage_mens_knitwear.webp", "editorial/index_category_womens_02.webp"],
  BOTTOM: ["editorial/listPage_mens_trousers.webp", "editorial/listPage_womens_trousers.webp"],
  DRESS: ["editorial/listPage_womens_dresses.webp", "editorial/listPage_womens_bg_01.webp"],
  SHOES: ["editorial/listCardSlotPage_mens_jackets_a03.webp", "editorial/listCardSlotPage_mens_shoes_a02.webp"],
  BAG: ["editorial/index_category_bags_01.webp", "editorial/listPage_bags_loafer.webp"],
  ACC: ["editorial/index_category_acc_01.webp", "editorial/index_category_acc_02.webp"],
};

/** MEDIA_URL(저장소 상대 경로) → 화면 경로. 프록시가 /media/**를 백엔드로 넘긴다 (IM-343 A) */
export function mediaSrc(path: string | null | undefined): string | undefined {
  if (!path) return undefined;
  return /^https?:\/\//.test(path) ? path : `/media/${path}`;
}
