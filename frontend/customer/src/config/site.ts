import { NOTICES_ENABLED } from "./display";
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
    { label: "Track Your Order", href: "/track-order" },
    { label: "Shipping & Returns", href: "/shipping-returns" },
    ...(NOTICES_ENABLED ? [{ label: "Notices", href: "/notices" }] : []),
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
    { label: "Privacy & Cookies Policy", href: "/privacy" },
  ],
} as const;

// 메가 메뉴 타일 2장 (시안 헤더의 부서별 이미지, IM-336 A): 이미지·글자·링크. 이미지는 데모 시드가 로컬 미디어 editorial/에 복사한다(저장소에 없음, IM-338 A).
// 성별이 나뉘는 분류는 All Men's / All Women's(성별 조건, IM-363 B), 원피스·점프슈트는 중분류, 가방·액세서리는 New In / All.
// 사진은 타일과 비율이 같은 전신 컷(4:5)이나 제품 컷만 쓴다 (2026-12-13 사용자 지시: 머리 한쪽만 나오면 안 됨)
export type NavTile = { image: string; alt: string; label: string; href: string };
const ed = (f: string) => `editorial/${f}`;
const byGender = (path: string, men: string, menAlt: string, women: string, womenAlt: string): NavTile[] => [
  { image: ed(men), alt: menAlt, label: "All Men’s", href: `/category/${path}?gender=MALE` },
  { image: ed(women), alt: womenAlt, label: "All Women’s", href: `/category/${path}?gender=FEMALE` },
];
export const navTiles: Record<string, NavTile[] | undefined> = {
  OUTER: byGender("OUTER", "mensPatchPocketJacketInBeige_a01.webp", "Man wearing a beige patch pocket jacket", "womensFittedWaistTailoredJacketInForestGreen_a01.webp", "Woman wearing a forest green fitted tailored jacket"),
  TOP: byGender("TOP", "mensContrastStripedCrewNeckJumperInMint_a01.webp", "Man wearing a mint striped crew neck jumper", "womensSleeveTieWaistedJumperInCobalt_a01.webp", "Woman wearing a cobalt jumper with tied sleeves"),
  BOTTOM: byGender("BOTTOM", "mensTwistedWorkwearJeansInBrightOrange_a01.webp", "Man wearing bright orange workwear jeans", "womensFoldOverTrousersInBlack_a01.webp", "Woman wearing black fold over trousers"),
  SHOES: byGender("SHOES", "mensChelseaLoaferBootsInBlack_a05.webp", "Black leather Chelsea loafer boots", "womensRuffleBallerinaFlatsInBrown_a02.webp", "Brown ruffle ballerina flats"),
  // 점프슈트는 데모 상품·시안 사진이 없어 사진이 생기면 둘째 타일 { label: "All Jumpsuit", href: "/category/DRESS/JUMPSUIT" }를 더한다
  DRESS: [{ image: ed("womensKnottedWaistLonglineDressInBlack_a01.webp"), alt: "Woman wearing a black knotted waist longline dress", label: "All Dress", href: "/category/DRESS/ONEPIECE" }],
  BAG: [
    { image: ed("index_category_bags_01.webp"), alt: "Woman in a striped knit carrying an orange canvas tote", label: "New In", href: "/category/BAG?sort=NEW" },
    { image: ed("listPage_bags_loafer.webp"), alt: "Man in a blue shirt carrying a brown leather crossbody bag", label: "All Bag", href: "/category/BAG" },
  ],
  ACC: [
    { image: ed("index_category_acc_01.webp"), alt: "Man wearing a fluffy white shearling hat", label: "New In", href: "/category/ACC?sort=NEW" },
    { image: ed("index_category_acc_02.webp"), alt: "Gold sculpted ring on striped fabric", label: "All Accessories", href: "/category/ACC" },
  ],
};

/** MEDIA_URL(저장소 상대 경로) → 화면 경로. 프록시가 /media/**를 백엔드로 넘긴다 (IM-343 A) */
export function mediaSrc(path: string | null | undefined): string | undefined {
  if (!path) return undefined;
  return path.startsWith("/media/") || /^https?:\/\//.test(path) ? path : `/media/${path}`;
}
