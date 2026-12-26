import { READY } from "./ready";

// 1차 관리자 메뉴 22개 (관리자 AD-36 A~AD-45 A, tools/pdfgen/adm/data.py MENUS와 같은 코드·이름). 그룹 6개로 묶어 왼쪽에 보인다 (IM-540 A).
// screen은 설계 화면 PDF(docs/pdf/화면/관리자/) 이름, 아직 화면이 없는 메뉴는 "준비 중" 쪽에 보인다 (IM-541 A).
/** tabOf: 권한은 따로지만 왼쪽 메뉴에는 없고 그 메뉴의 탭으로 여는 것 (고객센터, IM-1411 A) */
/** also: 이 메뉴에 딸린 다른 경로(사이드바가 함께 켜짐, 관리자 03 결제 탭 IM-561 A) */
export type MenuItem = { code: string; name: string; path: string; screen: string; also?: string[]; tabOf?: string };
export type MenuGroup = { name: string; items: MenuItem[] };

export const MENU_GROUPS: MenuGroup[] = [
  {
    name: "상품",
    items: [
      { code: "PRD_STYLE", name: "상품 등록·심사", path: "/products/styles", also: ["/products/functional-claims"], screen: "관리자_상품_화면.pdf" },
      { code: "PRD_PRICE_CHANGE", name: "가격 변경 요청·결재", path: "/products/price-changes", screen: "관리자_가격_화면.pdf" },
      { code: "PRD_MASTER", name: "브랜드·시즌·컬러·관리 분류", path: "/products/masters", also: ["/products/fabrics"], screen: "관리자_상품마스터_화면.pdf" },
      { code: "PRM_DISCOUNT_POLICY", name: "할인·쿠폰", path: "/discounts", screen: "관리자_프로모션_화면.pdf", also: ["/discount-policies", "/campaigns", "/coupon-packs"] },   // 22번 (AD-59 A, IM-1405 A)
      { code: "PRM_MEMBER_COUPON", name: "회원 쿠폰", path: "/discounts/member-coupons", screen: "관리자_프로모션_화면.pdf", tabOf: "PRM_DISCOUNT_POLICY" },   // 22번 (AD-61 A)
      { code: "PRM_EXHIBITION", name: "기획전", path: "/exhibitions", screen: "관리자_전시_화면.pdf" },   // 22번 (PM-406 A, IM-1413 A)
      ...(READY.contents ? [{ code: "PRM_DISPLAY_CONTENT", name: "매거진·룩북", path: "/contents", screen: "관리자_전시_화면.pdf" }] : []),   // 22번 (PM-404 B, IM-1418 A)
      ...(READY.home ? [   // 22번 (IM-1424 A)
        { code: "PRM_DISPLAY_PAGE", name: "메인 화면", path: "/home-pages", screen: "관리자_전시_화면.pdf" },
        { code: "PRM_DISPLAY_CATEGORY", name: "고객 메뉴", path: "/display-menus", screen: "관리자_전시_화면.pdf" },
      ] : []),
      { code: "PRM_SEARCH_DICTIONARY", name: "검색 사전", path: "/search-dictionary", screen: "관리자_전시_화면.pdf" },
      { code: "PRM_REVIEW", name: "상품평", path: "/reviews", screen: "관리자_리뷰_화면.pdf" },   // 22번 (AD-56 A, IM-1400 A)
    ],
  },
  {
    name: "회원·주문",
    items: [
      { code: "MBR_MEMBER", name: "회원 관리", path: "/members", screen: "관리자_회원_화면.pdf" },
      { code: "MBR_REQUEST", name: "계정 합치기", path: "/account-merges", screen: "관리자_회원_화면.pdf", tabOf: "MBR_MEMBER" },
      { code: "MBR_TAG", name: "회원 태그", path: "/members/tags", screen: "관리자_회원_화면.pdf", tabOf: "MBR_MEMBER" },
      { code: "MBR_SANCTION", name: "회원 제재", path: "/members/sanctions", also: ["/members/employees"], screen: "관리자_회원_화면.pdf", tabOf: "MBR_MEMBER" },
      { code: "ORD_ORDER", name: "주문 목록·상세", path: "/orders", screen: "관리자_주문_화면.pdf" },
      { code: "PAY_DEPOSIT", name: "예치금 출금", path: "/deposit-payouts", screen: "관리자_결제_화면.pdf" },
      { code: "PAY_PAYMENT", name: "결제·환불·예외 처리", path: "/payments", screen: "관리자_결제_화면.pdf", also: ["/refund-requests", "/payment-exceptions", "/payment-webhooks", "/payment-environment"] },
      { code: "CLM_INQUIRY", name: "고객센터", path: "/inquiries", screen: "관리자_고객센터_화면.pdf", also: ["/product-questions", "/faqs", "/inquiry-satisfaction"] },   // 22번 (IM-1411 A)
      { code: "CLM_PRODUCT_QNA", name: "상품 Q&A", path: "/product-questions", screen: "관리자_고객센터_화면.pdf", tabOf: "CLM_INQUIRY" },
      { code: "CLM_FAQ", name: "자주 묻는 질문", path: "/faqs", screen: "관리자_고객센터_화면.pdf", tabOf: "CLM_INQUIRY" },
      { code: "PAY_PG_SETTING", name: "PG 라우팅·카드사 계약", path: "/pg-settings", screen: "관리자_결제_화면.pdf" },   // 관리자 25 (AD-54 A, IM-886 A)
    ],
  },
  {
    name: "재고·물류",
    items: [
      { code: "INV_STOCK", name: "재고 현황·조정·창고 이동·예외", path: "/stocks", screen: "관리자_재고_화면.pdf", also: ["/freebie-items", "/freebie-stocks", "/freebie-purchases", "/stock-exceptions", "/stock-transfers", "/set-conversions", "/stock-recon-runs", "/opening-stocks", "/supply-stocks", "/supply-items", "/supply-purchases", "/supply-transfers"] },
      { code: "INV_GRADE_STANDARD", name: "재고 등급 기준", path: "/stocks/grade-standards", screen: "관리자_재고_화면.pdf" },
      { code: "DLV_SHIPMENT", name: "출고·배송·택배 기준", path: "/shipments", screen: "관리자_출고작업_화면.pdf", also: ["/courier-rates", "/remote-areas", "/pickups", "/lost-claims", "/delivery-accidents"] },
      { code: "SCM_WAREHOUSE_SETUP", name: "창고·로케이션", path: "/warehouses", screen: "관리자_운영_화면.pdf" },
    ],
  },
  {
    name: "생산·구매",   // 4차 (30번, IM-1408 A). 입고·검수는 "재고·물류"에 둔다
    items: [
      { code: "SCM_SUPPLIER", name: "협력사", path: "/suppliers", screen: "관리자_생산소싱_화면.pdf", also: ["/supplier-account-checks"] },
      { code: "SCM_PURCHASE_ORDER", name: "발주", path: "/purchase-orders", screen: "관리자_생산소싱_화면.pdf", also: ["/purchase-order-changes"] },
      { code: "SCM_PRODUCTION_QUALITY", name: "생산 진행", path: "/production-progress", screen: "관리자_생산소싱_화면.pdf", also: ["/color-swatches"] },
      { code: "SCM_SUPPLIER_PAYMENT", name: "협력사 대금", path: "/supplier-payments", screen: "관리자_생산소싱_화면.pdf", also: ["/purchase-ledger", "/supplier-bank-accounts"] },
      { code: "SCM_IMPORT_COST", name: "입고 원가", path: "/receipt-costs", screen: "관리자_생산소싱_화면.pdf", also: ["/cargo-shipments", "/landed-cost-charges", "/exchange-rates", "/cargo-loss-claims"] },
      { code: "SCM_WAREHOUSE_WORK", name: "입고·검수", path: "/receipts", screen: "관리자_창고_화면.pdf", also: ["/receipt-inspections", "/vendor-return-carry-outs"] },
    ],
  },
  {
    name: "정산",   // 4차 (30번, IM-1602~1606 A). 제휴 지급은 화면이 생길 때 더한다
    items: [
      { code: "INV_MONTHLY_CLOSING", name: "재고 월 마감", path: "/stock-closings", screen: "관리자_재고_화면.pdf" },
      { code: "SCM_SETTLEMENT_CLOSING", name: "월 마감", path: "/settlement-closings", screen: "관리자_정산_화면.pdf" },
      { code: "SCM_SETTLEMENT_RECONCILIATION", name: "대사", path: "/settlement-differences", screen: "관리자_정산_화면.pdf", also: ["/settlement-runs", "/settlement-files", "/bank-transactions"] },
      { code: "SCM_SETTLEMENT_ADJUSTMENT", name: "손실·조정", path: "/settlement-adjustments", screen: "관리자_정산_화면.pdf" },
    ],
  },
  {
    name: "통계",
    items: [
      { code: "SYS_STAT_SALES", name: "매출 통계", path: "/stats/sales", screen: "관리자_통계_화면.pdf" },
      { code: "SYS_STAT_PRODUCT", name: "상품 판매 통계", path: "/stats/products", screen: "관리자_통계_화면.pdf", also: ["/stats/simulator"] },
      { code: "SYS_STAT_MEMBER", name: "회원 통계", path: "/stats/members", screen: "관리자_통계_화면.pdf" },
    ],
  },
  {
    name: "운영",
    items: [
      { code: "SYS_NOTIFICATION", name: "알림 발송", path: "/notifications", screen: "관리자_운영_화면.pdf" },
      { code: "PRM_NOTICE", name: "공지", path: "/notices", screen: "관리자_전시_화면.pdf" },   // 22번 (PM-406 A, IM-1413 A)
      { code: "SYS_BATCH", name: "배치 이력·수동 실행", path: "/batches", screen: "관리자_운영_화면.pdf" },
      { code: "SYS_CODE", name: "공통코드·정책값", path: "/codes", screen: "관리자_운영_화면.pdf" },
      { code: "SYS_BUSINESS_CALENDAR", name: "영업일 달력", path: "/business-calendar", screen: "관리자_시스템_화면.pdf" },
      { code: "SYS_EXTERNAL_VENDOR", name: "외부 업체", path: "/vendors", screen: "관리자_시스템_화면.pdf" },
    ],
  },
  {
    name: "관리자·보안",
    items: [
      { code: "SYS_ADMIN_USER", name: "관리자 계정", path: "/admin-users", screen: "관리자_계정_화면.pdf" },
      { code: "SYS_ADMIN_ROLE", name: "역할·권한", path: "/admin-roles", screen: "관리자_계정_화면.pdf" },
      { code: "SYS_PII_ACCESS_LOG", name: "개인정보 접속 기록 점검", path: "/pii-access-logs", screen: "관리자_시스템_화면.pdf" },
      { code: "SYS_ADMIN_ACTION_LOG", name: "작업 로그·데이터 변경 로그", path: "/action-logs", screen: "관리자_시스템_화면.pdf" },
      { code: "SYS_PII_BREACH", name: "개인정보 유출 대응", path: "/pii-breaches", screen: "관리자_시스템_화면.pdf" },   // AD-55 A·IM-899 A, 화면 IM-902 A
    ],
  },
];

/**
 * 메뉴 둘이 함께 쓰는 화면 (관리자 35 반품, 구현 IM-958 A). 권한 표의 메뉴가 아니라 MENUS에 넣지 않는다(대시보드와 같음).
 * anyOf: 이 메뉴 READ 중 하나라도 있으면 보임 (백엔드 AdminReturnListController와 같음). after: 왼쪽 메뉴에서 이 메뉴 바로 아래
 */
export const RETURNS_PAGE = { label: "반품", path: "/returns", group: "회원·주문", after: "ORD_ORDER", anyOf: ["ORD_ORDER", "DLV_SHIPMENT"] };

/** 업체 반품 (4차, 30번, IM-1590 A): 발주와 같은 권한이라 메뉴표에 넣지 않고 발주 바로 아래에 둔다 */
export const VENDOR_RETURNS_PAGE = { label: "업체 반품", path: "/vendor-returns", group: "생산·구매", after: "SCM_PURCHASE_ORDER", anyOf: ["SCM_PURCHASE_ORDER"] };
/** 생산 계획 (4차, 30번, IM-1593 A): 이것도 발주와 같은 권한이다. 시즌 계획과 목표 원가는 이 화면의 탭 */
export const PRODUCTION_PLANS_PAGE = { label: "생산 계획", path: "/production-plans", group: "생산·구매", after: "SCM_PURCHASE_ORDER", anyOf: ["SCM_PURCHASE_ORDER"] };
export const SHARED_PAGES = [RETURNS_PAGE, PRODUCTION_PLANS_PAGE, VENDOR_RETURNS_PAGE];

export const MENUS: MenuItem[] = MENU_GROUPS.flatMap((g) => g.items);

/**
 * 그룹 맨 위 "○○ 대시보드" (관리자 33, 구현 IM-951~IM-953). 권한 표(PermissionGrid)·작업 로그 화면 이름은 메뉴가 아니라 MENUS에 넣지 않는다.
 * anyOf: 이 메뉴 READ 중 하나라도 있으면 보임 (백엔드 AdminDashboardService.MENUS와 같음)
 */
export type DashboardItem = { name: string; label: string; path: string; anyOf: string[] };
const dash = (name: string, label: string, anyOf: string[]): DashboardItem => ({ name, label, path: `/dashboards/${name}`, anyOf });
export const DASHBOARDS: Record<string, DashboardItem[]> = {
  "상품": [dash("products", "상품 대시보드", ["PRD_STYLE"])],
  "회원·주문": [dash("members", "회원 대시보드", ["MBR_MEMBER"]), dash("orders", "주문 대시보드", ["ORD_ORDER"])],   // 회원이 주문보다 앞 (사용자 지시 2026-12-20)
  "재고·물류": [dash("inventory", "재고·물류 대시보드", ["INV_STOCK", "DLV_SHIPMENT"])],
  "통계": [dash("stats", "통계 대시보드", ["SYS_STAT_SALES"]), dash("analytics", "애널리틱스 대시보드", ["SYS_STAT_SALES"])],
  "운영": [dash("notifications", "메시지 대시보드", ["SYS_NOTIFICATION"])],
  "관리자·보안": [dash("security", "관리자·보안 대시보드", ["SYS_ADMIN_USER", "SYS_PII_ACCESS_LOG"])],
};
export const ALL_DASHBOARDS: DashboardItem[] = Object.values(DASHBOARDS).flat();

/** 왼쪽 메뉴에 보일 것. 탭으로 여는 메뉴의 권한만 있어도 부모를 보이고, 그때는 볼 수 있는 첫 탭으로 간다 */
export function shownItems(items: MenuItem[], allow: (code: string) => boolean): MenuItem[] {
  return items.flatMap((m) => {
    if (m.tabOf) return [];
    const first = [m, ...items.filter((x) => x.tabOf === m.code)].find((x) => allow(x.code));
    return first ? [{ ...m, path: first.path, also: [m.path, ...(m.also ?? [])] }] : [];
  });
}

/** 지금 경로가 이 메뉴(또는 그 상세·딸린 경로)인지 */
export function menuActive(m: MenuItem, pathname: string): boolean {
  const on = (p: string) => pathname === p || pathname.startsWith(`${p}/`);
  // 다른 메뉴의 경로가 이 메뉴 경로 아래에 있으면(/stocks 아래 /stocks/grade-standards) 그쪽만 켠다
  if (MENUS.some((o) => o.code !== m.code && o.tabOf !== m.code && o.path.startsWith(`${m.path}/`) && on(o.path))) return false;
  return [m.path, ...(m.also ?? [])].some(on);
}
