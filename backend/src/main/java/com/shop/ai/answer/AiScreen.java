package com.shop.ai.answer;

/** 답이 가리킬 수 있는 관리자 화면 (구현 명세 2장). 모두 목록 화면이고, 그 메뉴를 볼 수 있는 사람에게만 링크를 준다 */
public enum AiScreen {
    SUPPLY_DEADLINES("공급 기한", "/orders/supply-deadlines", "ORD_ORDER"),
    ORDERS("주문 목록", "/orders", "ORD_ORDER"),
    SHIPMENTS("출고 목록", "/shipments", "DLV_SHIPMENT"),
    PAYMENT_EXCEPTIONS("결제 예외 처리함", "/payment-exceptions", "PAY_PAYMENT"),
    REFUNDS("환불 요청", "/refund-requests", "PAY_PAYMENT"),
    STOCKS("재고 목록", "/stocks", "INV_STOCK"),
    STOCK_EXCEPTIONS("재고 예외", "/stock-exceptions", "INV_STOCK"),
    RECON_RUNS("재고 대사 실행", "/stock-recon-runs", "INV_STOCK"),
    BATCHES("배치 작업", "/batches", "SYS_BATCH"),
    STYLES("상품 목록", "/products/styles", "PRD_STYLE"),
    PRICE_REQUESTS("가격 변경 요청", "/products/price-changes", "PRD_PRICE_CHANGE"),
    SALES_STAT("매출 통계", "/stats/sales", "SYS_STAT_SALES"),
    PRODUCT_STAT("상품 통계", "/stats/products", "SYS_STAT_PRODUCT"),
    MEMBER_STAT("회원 통계", "/stats/members", "SYS_STAT_MEMBER");

    public final String label, path, menu;

    AiScreen(String label, String path, String menu) {
        this.label = label;
        this.path = path;
        this.menu = menu;
    }
}
