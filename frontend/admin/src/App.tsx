import { SupplyDeadlinePage } from "./pages/orders/SupplyDeadlinePage";
import { StyleListPage } from "./pages/products/StyleListPage";
import { StyleDetailPage } from "./pages/products/StyleDetailPage";
import { PriceRequestListPage } from "./pages/prices/PriceRequestListPage";
import { PriceUploadPage } from "./pages/prices/PriceUploadPage";
import { PriceRequestNewPage } from "./pages/prices/PriceRequestNewPage";
import { PriceRequestDetailPage } from "./pages/prices/PriceRequestDetailPage";
import { BrandPage } from "./pages/masters/BrandPage";
import { CodePage } from "./pages/ops/CodePage";
import { CalendarPage } from "./pages/ops/CalendarPage";
import { VendorPage } from "./pages/ops/VendorPage";
import { SeasonPage } from "./pages/masters/SeasonPage";
import { CategoryPage } from "./pages/masters/CategoryPage";
import { ColorPage } from "./pages/masters/ColorPage";
import { WarehouseListPage } from "./pages/warehouses/WarehouseListPage";
import { WarehouseDetailPage } from "./pages/warehouses/WarehouseDetailPage";
import { OpeningStockListPage } from "./pages/stocks/OpeningStockListPage";
import { OpeningStockNewPage } from "./pages/stocks/OpeningStockNewPage";
import { GradeStandardPage } from "./pages/stocks/GradeStandardPage";
import { MemberListPage } from "./pages/members/MemberListPage";
import { MemberDetailPage } from "./pages/members/MemberDetailPage";
import { ManualGradePage } from "./pages/members/ManualGradePage";
import { QueryClientProvider } from "@tanstack/react-query";
import { createBrowserRouter, Navigate, RouterProvider } from "react-router";
import { queryClient } from "./lib/queryClient";
import { MENUS, RETURNS_PAGE } from "./config/menu";
import { AdminShell } from "./components/layout/AdminShell";
import { LoginPage } from "./pages/LoginPage";
import { HomePage } from "./pages/HomePage";
import { MenuPage, NotFound } from "./pages/MenuPage";
import { PageError, RootError } from "./pages/ErrorPage";
import { DashboardPage } from "./pages/dashboards/DashboardPage";
import { AiUsagePage } from "./pages/ai/AiUsagePage";
import { TestRunListPage } from "./pages/ai/TestRunListPage";
import { TestRunDetailPage } from "./pages/ai/TestRunDetailPage";
import { AI_MENU } from "./lib/aiAdmin";
import { AiOpsPage } from "./pages/ops-center/AiOpsPage";
import { AiRunOpsPage } from "./pages/ops-center/AiRunOpsPage";
import { IntegrityOpsPage } from "./pages/ops-center/IntegrityOpsPage";
import { OpsOnly } from "./pages/ops-center/OpsFrame";
import { SystemOpsPage } from "./pages/ops-center/SystemOpsPage";
import { DesignDocPage } from "./pages/ai/DesignDocPage";
import { RequireMenu } from "./components/layout/RequireMenu";
import { OrderListPage } from "./pages/orders/OrderListPage";
import { OrderDetailPage } from "./pages/orders/OrderDetailPage";
import { PaymentListPage } from "./pages/payments/PaymentListPage";
import { PaymentDetailPage } from "./pages/payments/PaymentDetailPage";
import { RefundListPage } from "./pages/payments/RefundListPage";
import { RefundDetailPage } from "./pages/payments/RefundDetailPage";
import { PgSettingPage } from "./pages/payments/PgSettingPage";
import { PaymentExceptionPage } from "./pages/payments/PaymentExceptionPage";
import { ShipmentListPage } from "./pages/shipments/ShipmentListPage";
import { NonOrderNewPage } from "./pages/shipments/NonOrderNewPage";
import { ShipmentDetailPage } from "./pages/shipments/ShipmentDetailPage";
import { StockListPage } from "./pages/stocks/StockListPage";
import { StockDetailPage } from "./pages/stocks/StockDetailPage";
import { StockExceptionListPage } from "./pages/stocks/StockExceptionListPage";
import { StockExceptionDetailPage } from "./pages/stocks/StockExceptionDetailPage";
import { ReconRunListPage } from "./pages/stocks/ReconRunListPage";
import { TransferListPage } from "./pages/stocks/TransferListPage";
import { TransferDetailPage } from "./pages/stocks/TransferDetailPage";
import { SetConversionPage } from "./pages/stocks/SetConversionPage";
import type { ReactNode } from "react";
import { PurchaseOrderChangePage } from "./pages/purchase-orders/PurchaseOrderChangePage";
import { PurchaseOrderDetailPage } from "./pages/purchase-orders/PurchaseOrderDetailPage";
import { PurchaseOrderEditPage, PurchaseOrderNewPage } from "./pages/purchase-orders/PurchaseOrderFormPage";
import { PurchaseOrderListPage } from "./pages/purchase-orders/PurchaseOrderListPage";
import { InspectionPage } from "./pages/receipts/InspectionPage";
import { PurchaseLedgerPage } from "./pages/payables/PurchaseLedgerPage";
import { SupplierAccountListPage } from "./pages/payables/SupplierAccountListPage";
import { SupplyPurchaseDetailPage, SupplyPurchaseListPage } from "./pages/supplies/SupplyPurchasePages";
import { SupplyTransferDetailPage, SupplyTransferListPage } from "./pages/supplies/SupplyTransferPages";
import { CargoShipmentDetailPage } from "./pages/importing/CargoShipmentDetailPage";
import { CargoShipmentListPage } from "./pages/importing/CargoShipmentListPage";
import { CargoShipmentNewPage } from "./pages/importing/CargoShipmentNewPage";
import { CustomsPage } from "./pages/importing/CustomsPage";
import { ExchangeRatePage } from "./pages/importing/ExchangeRatePage";
import { ChargePage } from "./pages/importing/ChargePage";
import { ColorSwatchPage } from "./pages/production/ColorSwatchPage";
import { PlanDetailPage } from "./pages/production/PlanDetailPage";
import { PlanListPage } from "./pages/production/PlanListPage";
import { ProductionProgressPage } from "./pages/production/ProductionProgressPage";
import { SeasonPlanPage } from "./pages/production/SeasonPlanPage";
import { TargetCostPage } from "./pages/production/TargetCostPage";
import { SupplyItemPage } from "./pages/supplies/SupplyItemPage";
import { SupplyStockDetailPage } from "./pages/supplies/SupplyStockDetailPage";
import { SupplyStockListPage } from "./pages/supplies/SupplyStockListPage";
import { AdjustmentLedgerPage } from "./pages/settlement/AdjustmentLedgerPage";
import { AdjustmentPage } from "./pages/settlement/AdjustmentPage";
import { BankPage } from "./pages/settlement/BankPage";
import { ClosingDetailPage } from "./pages/settlement/ClosingDetailPage";
import { ClosingListPage } from "./pages/settlement/ClosingListPage";
import { DifferencePage } from "./pages/settlement/DifferencePage";
import { FilePage } from "./pages/settlement/FilePage";
import { RunPage } from "./pages/settlement/RunPage";
import { SupplierAccountCheckPage } from "./pages/suppliers/SupplierAccountCheckPage";
import { SupplierPaymentDetailPage } from "./pages/payables/SupplierPaymentDetailPage";
import { SupplierPaymentEditPage, SupplierPaymentNewPage } from "./pages/payables/SupplierPaymentFormPage";
import { SupplierPaymentListPage } from "./pages/payables/SupplierPaymentListPage";
import { ReceiptCostListPage } from "./pages/receipt-costs/ReceiptCostListPage";
import { CargoLossListPage } from "./pages/cargo-loss/CargoLossListPage";
import { CargoLossDetailPage } from "./pages/cargo-loss/CargoLossDetailPage";
import { CargoLossFormPage } from "./pages/cargo-loss/CargoLossFormPage";
import { VendorReturnCarryOutListPage, VendorReturnCarryOutPage } from "./pages/vendor-returns/VendorReturnCarryOutPages";
import { VendorReturnDetailPage } from "./pages/vendor-returns/VendorReturnDetailPage";
import { VendorReturnListPage } from "./pages/vendor-returns/VendorReturnListPage";
import { VendorReturnNewPage } from "./pages/vendor-returns/VendorReturnNewPage";
import { ReceiptDetailPage } from "./pages/receipts/ReceiptDetailPage";
import { ReceiptListPage } from "./pages/receipts/ReceiptListPage";
import { ReceiptNewPage } from "./pages/receipts/ReceiptNewPage";
import { SupplierListPage } from "./pages/suppliers/SupplierListPage";
import { SupplierNewPage } from "./pages/suppliers/SupplierNewPage";
import { SupplierDetailPage } from "./pages/suppliers/SupplierDetailPage";
import { BatchJobPage } from "./pages/batches/BatchJobPage";
import { BatchRunListPage } from "./pages/batches/BatchRunListPage";
import { BatchRunDetailPage } from "./pages/batches/BatchRunDetailPage";
import { NotificationSendPage } from "./pages/notifications/NotificationSendPage";
import { NotificationTemplatePage } from "./pages/notifications/NotificationTemplatePage";
import { AdminUserListPage } from "./pages/accounts/AdminUserListPage";
import { AdminUserDetailPage } from "./pages/accounts/AdminUserDetailPage";
import { RolePage } from "./pages/accounts/RolePage";
import { PermissionReviewPage } from "./pages/accounts/PermissionReviewPage";
import { AccessLogPage } from "./pages/audit/AccessLogPage";
import { AccessReviewPage } from "./pages/audit/AccessReviewPage";
import { PurgeReviewPage } from "./pages/audit/PurgeReviewPage";
import { WebhookReviewPage } from "./pages/payments/WebhookReviewPage";
import { ReturnListPage } from "./pages/returns/ReturnListPage";
import { BreachListPage } from "./pages/breaches/BreachListPage";
import { BreachDetailPage } from "./pages/breaches/BreachDetailPage";
import { ActionLogPage } from "./pages/audit/ActionLogPage";
import { DataChangePage } from "./pages/audit/DataChangePage";
import { SalesStatPage } from "./pages/stats/SalesStatPage";
import { ProductStatPage } from "./pages/stats/ProductStatPage";
import { MemberStatPage } from "./pages/stats/MemberStatPage";
import { AttributionStatPage } from "./pages/stats/AttributionStatPage";

// 화면이 생긴 메뉴 (관리자 02부터). 없는 메뉴는 MenuPage "준비 중" (IM-541 A)
const SCREENS: Record<string, { path: string; element: ReactNode }[]> = {
  // 관리자 14 운영: 배치 (작업 목록 + 실행 이력·상세)와 알림 (발송 조회 + 템플릿), IM-716~IM-721
  // 관리자 15 계정·역할: 계정 목록 → 상세, 역할 목록 + 상세(권한 표)와 정기 점검 탭 (IM-722~IM-727)
  SYS_ADMIN_USER: [
    { path: "admin-users", element: <AdminUserListPage /> },
    { path: "admin-users/:id", element: <AdminUserDetailPage /> },
  ],
  SYS_ADMIN_ROLE: [
    { path: "admin-roles", element: <RolePage /> },
    { path: "admin-roles/review", element: <PermissionReviewPage /> },
  ],
  // 관리자 16 감사 기록: 접속 기록(목록 + 상세, 점검 탭), 작업 로그·데이터 변경 로그(목록 + 상세) (IM-729~IM-734)
  SYS_PII_ACCESS_LOG: [
    { path: "pii-access-logs", element: <AccessLogPage /> },
    { path: "pii-access-logs/review", element: <AccessReviewPage /> },
    { path: "pii-access-logs/purge-review", element: <PurgeReviewPage /> },   // 파기 결과 확인 (IM-905 A)
  ],
  // 개인정보 유출 대응 (AD-55 A·IM-899 A, 화면 IM-902 A)
  SYS_PII_BREACH: [
    { path: "pii-breaches", element: <BreachListPage /> },
    { path: "pii-breaches/:incidentNo", element: <BreachDetailPage /> },
  ],
  SYS_ADMIN_ACTION_LOG: [
    { path: "action-logs", element: <ActionLogPage /> },
    { path: "action-logs/data-changes", element: <DataChangePage /> },
  ],
  // 관리자 17 통계: 매출·상품 판매·회원 (IM-739~IM-745)
  SYS_STAT_SALES: [{ path: "stats/sales", element: <SalesStatPage /> }],
  SYS_STAT_PRODUCT: [{ path: "stats/products", element: <ProductStatPage /> }],
  SYS_STAT_MEMBER: [{ path: "stats/members", element: <MemberStatPage /> }, { path: "stats/members/attribution", element: <AttributionStatPage /> }],
  SYS_BATCH: [
    { path: "batches", element: <BatchJobPage /> },
    { path: "batches/runs", element: <BatchRunListPage /> },
    { path: "batches/runs/:runId", element: <BatchRunDetailPage /> },
  ],
  SYS_NOTIFICATION: [
    { path: "notifications", element: <NotificationSendPage /> },
    { path: "notifications/templates", element: <NotificationTemplatePage /> },
  ],
  SYS_CODE: [{ path: "codes", element: <CodePage /> }],
  SYS_BUSINESS_CALENDAR: [{ path: "business-calendar", element: <CalendarPage /> }],
  SYS_EXTERNAL_VENDOR: [{ path: "vendors", element: <VendorPage /> }],
  // 관리자 07 상품 등록·심사: 목록·상세, 처리는 상세 안 구역마다 창 (IM-593 B, IM-594 A)
  PRD_STYLE: [
    { path: "products/styles", element: <StyleListPage /> },
    { path: "products/styles/:styleId", element: <StyleDetailPage /> },
  ],
  PRD_PRICE_CHANGE: [
    { path: "products/price-changes", element: <PriceRequestListPage /> },
    { path: "products/price-changes/new", element: <PriceRequestNewPage /> },
    { path: "products/price-changes/upload", element: <PriceUploadPage /> },
    { path: "products/price-changes/:requestNo", element: <PriceRequestDetailPage /> },
  ],
  // 관리자 10 상품 마스터: 탭 4개, 탭마다 왼쪽 목록 + 오른쪽 상세 한 쪽 (IM-640 A)
  PRD_MASTER: [
    { path: "products/masters", element: <Navigate to="/products/masters/brands" replace /> },
    { path: "products/masters/brands", element: <BrandPage /> },
    { path: "products/masters/seasons", element: <SeasonPage /> },
    { path: "products/masters/categories", element: <CategoryPage /> },
    { path: "products/masters/colors", element: <ColorPage /> },
  ],
  // 관리자 11 창고·로케이션 (IM-658 A)
  SCM_WAREHOUSE_SETUP: [
    { path: "warehouses", element: <WarehouseListPage /> },
    { path: "warehouses/:id", element: <WarehouseDetailPage /> },
  ],
  // 관리자 11 재고 등급 기준: 네 등급 보이고 발행·취소는 등급 없음만 (IM-662 A)
  INV_GRADE_STANDARD: [{ path: "stocks/grade-standards", element: <GradeStandardPage /> }],
  // 관리자 12 회원 관리: 목록·상세 + 수동 등급 쪽 (IM-677 A, IM-680 C)
  MBR_MEMBER: [
    { path: "members", element: <MemberListPage /> },
    { path: "members/manual-grades", element: <ManualGradePage /> },
    { path: "members/:memberNo", element: <MemberDetailPage /> },
  ],
  ORD_ORDER: [
    { path: "orders", element: <OrderListPage /> },
    { path: "orders/supply-deadlines", element: <SupplyDeadlinePage /> },
    { path: "orders/:orderNo", element: <OrderDetailPage /> },
  ],
  // 관리자 03 결제 메뉴: 경로 3개 + 상세 2개, 쪽 위 탭 (IM-561 A)
  PAY_PAYMENT: [
    { path: "payments", element: <PaymentListPage /> },
    { path: "payments/:paymentNo", element: <PaymentDetailPage /> },
    { path: "refund-requests", element: <RefundListPage /> },
    { path: "refund-requests/:id", element: <RefundDetailPage /> },
    { path: "payment-exceptions", element: <PaymentExceptionPage /> },
    { path: "payment-webhooks", element: <WebhookReviewPage /> },   // 운영 검토 웹훅 (IM-904 A)
  ],
  PAY_PG_SETTING: [
    { path: "pg-settings", element: <PgSettingPage /> },
    { path: "pg-settings/card-contracts", element: <PgSettingPage /> },
    { path: "pg-settings/code-mappings", element: <PgSettingPage /> },
  ],
  // 관리자 04 출고·배송: 출고 요청 목록·상세, 출고 작업은 상세 안 (IM-577 A)
  DLV_SHIPMENT: [
    { path: "shipments", element: <ShipmentListPage /> },
    { path: "shipments/non-order/new", element: <NonOrderNewPage /> },
    { path: "shipments/:id", element: <ShipmentDetailPage /> },
  ],
  // 4차 생산·구매 (30번)
  SCM_SUPPLIER: [
    { path: "suppliers", element: <SupplierListPage /> },
    { path: "supplier-account-checks", element: <SupplierAccountCheckPage /> },
    { path: "suppliers/new", element: <SupplierNewPage /> },
    { path: "suppliers/:vendorId", element: <SupplierDetailPage /> },
  ],
  SCM_PRODUCTION_QUALITY: [   // 생산 진행 (4차, IM-1593 A)
    { path: "production-progress", element: <ProductionProgressPage /> },
    { path: "color-swatches", element: <ColorSwatchPage /> },
  ],
  SCM_PURCHASE_ORDER: [
    { path: "production-plans", element: <PlanListPage /> },   // 생산 계획 (4차, IM-1593 A)
    { path: "production-plans/:planId", element: <PlanDetailPage /> },
    { path: "season-plans", element: <SeasonPlanPage /> },
    { path: "target-costs", element: <TargetCostPage /> },
    { path: "purchase-orders", element: <PurchaseOrderListPage /> },
    { path: "purchase-orders/new", element: <PurchaseOrderNewPage /> },
    { path: "purchase-orders/:orderNo", element: <PurchaseOrderDetailPage /> },
    { path: "purchase-orders/:orderNo/edit", element: <PurchaseOrderEditPage /> },
    { path: "purchase-order-changes", element: <PurchaseOrderChangePage /> },
    { path: "vendor-returns", element: <VendorReturnListPage /> },
    { path: "vendor-returns/new", element: <VendorReturnNewPage /> },
    { path: "vendor-returns/:returnNo", element: <VendorReturnDetailPage /> },
  ],
  SCM_SUPPLIER_PAYMENT: [
    { path: "supplier-payments", element: <SupplierPaymentListPage /> },
    { path: "supplier-payments/new", element: <SupplierPaymentNewPage /> },
    { path: "supplier-payments/:paymentNo", element: <SupplierPaymentDetailPage /> },
    { path: "supplier-payments/:paymentNo/edit", element: <SupplierPaymentEditPage /> },
    { path: "purchase-ledger", element: <PurchaseLedgerPage /> },
    { path: "supplier-bank-accounts", element: <SupplierAccountListPage /> },   // 지급 계좌 (IM-1599 A)
  ],
  SCM_SETTLEMENT_CLOSING: [
    { path: "settlement-closings", element: <ClosingListPage /> },
    { path: "settlement-closings/:ym", element: <ClosingDetailPage /> },
  ],
  SCM_SETTLEMENT_RECONCILIATION: [
    { path: "settlement-differences", element: <DifferencePage /> },
    { path: "settlement-runs", element: <RunPage /> },
    { path: "settlement-files", element: <FilePage /> },
    { path: "bank-transactions", element: <BankPage /> },
  ],
  SCM_SETTLEMENT_ADJUSTMENT: [{ path: "settlement-adjustments", element: <AdjustmentPage /> }, { path: "settlement-adjustments/ledger", element: <AdjustmentLedgerPage /> }],
  SCM_IMPORT_COST: [
    { path: "cargo-shipments", element: <CargoShipmentListPage /> },   // 해외 조달 (4차, IM-1594 A·IM-1595 A)
    { path: "cargo-shipments/new", element: <CargoShipmentNewPage /> },
    { path: "cargo-shipments/:shipmentId", element: <CargoShipmentDetailPage /> },
    { path: "cargo-shipments/:shipmentId/customs", element: <CustomsPage /> },
    { path: "landed-cost-charges", element: <ChargePage /> },
    { path: "exchange-rates", element: <ExchangeRatePage /> },
    { path: "receipt-costs", element: <ReceiptCostListPage /> },
    { path: "cargo-loss-claims", element: <CargoLossListPage /> },
    { path: "cargo-loss-claims/new", element: <CargoLossFormPage key="new" /> },
    { path: "cargo-loss-claims/:claimNo", element: <CargoLossDetailPage /> },
    { path: "cargo-loss-claims/:claimNo/edit", element: <CargoLossFormPage key="edit" /> },
  ],
  SCM_WAREHOUSE_WORK: [
    { path: "receipts", element: <ReceiptListPage /> },
    { path: "receipts/new", element: <ReceiptNewPage /> },
    { path: "receipts/:receiptNo", element: <ReceiptDetailPage /> },
    { path: "receipt-inspections/:inspectionNo", element: <InspectionPage /> },
    { path: "vendor-return-carry-outs", element: <VendorReturnCarryOutListPage /> },
    { path: "vendor-return-carry-outs/:returnNo", element: <VendorReturnCarryOutPage /> },
  ],
  // 관리자 05 재고: 재고·예외·대사 실행, 관리자 06: 창고 이동·세트 풀기·되묶기 (IM-587 A). 탭은 목록에만 (IM-582 A)
  INV_STOCK: [
    { path: "supply-stocks", element: <SupplyStockListPage /> },   // 운영자재 (4차, IM-1597 A)
    { path: "supply-stocks/:stockId", element: <SupplyStockDetailPage /> },
    { path: "supply-items", element: <SupplyItemPage /> },
    { path: "supply-purchases", element: <SupplyPurchaseListPage /> },
    { path: "supply-purchases/:planId", element: <SupplyPurchaseDetailPage /> },
    { path: "supply-transfers", element: <SupplyTransferListPage /> },
    { path: "supply-transfers/:transferNo", element: <SupplyTransferDetailPage /> },
    { path: "stocks", element: <StockListPage /> },
    { path: "stocks/:stockId", element: <StockDetailPage /> },
    { path: "stock-exceptions", element: <StockExceptionListPage /> },
    { path: "stock-exceptions/:id", element: <StockExceptionDetailPage /> },
    { path: "stock-transfers", element: <TransferListPage /> },
    { path: "stock-transfers/:id", element: <TransferDetailPage /> },
    { path: "set-conversions", element: <SetConversionPage /> },
    { path: "stock-recon-runs", element: <ReconRunListPage /> },
    // 관리자 11 기초 재고 탭 (IM-659 A)
    { path: "opening-stocks", element: <OpeningStockListPage /> },
    { path: "opening-stocks/new", element: <OpeningStockNewPage /> },
  ],
};

// 관리자 앱 (관리자 01): 쪽 이동은 React Router (IM-538 A), 서버 데이터는 TanStack Query (IM-539 A).
// /login 밖은 모두 AdminShell 안(로그인·2차 인증·비밀번호 변경을 마친 세션만). 메뉴 22개는 화면이 생길 때까지 MenuPage (IM-541 A).
// 오류 경계 (관리자 18, IM-753 A): 메뉴 틀 안은 경로 없는 묶음의 PageError(위쪽 줄·메뉴 그대로), 틀·로그인 쪽은 RootError.
const router = createBrowserRouter([
  { path: "/login", element: <LoginPage />, errorElement: <RootError /> },
  {
    path: "/",
    element: <AdminShell />,
    errorElement: <RootError />,
    children: [
      {
        errorElement: <PageError />,
        children: [
          { index: true, element: <HomePage /> },
          ...MENUS.flatMap((m) =>
            SCREENS[m.code]
              ? SCREENS[m.code].map((r) => ({ path: r.path, element: <RequireMenu menu={m.code}>{r.element}</RequireMenu> }))
              : [{ path: m.path.slice(1), element: <MenuPage menu={m} /> }],
          ),
          // 관리자 33 대시보드 8개: 권한은 DashboardPage 안 (메뉴 READ 중 하나)
          { path: "dashboards/:name", element: <DashboardPage /> },
          // 관리자 35 반품 목록 (IM-958 A): 주문 조회 또는 출고 조회
          { path: RETURNS_PAGE.path.slice(1), element: <RequireMenu menu={RETURNS_PAGE.anyOf}><ReturnListPage /></RequireMenu> },
          { path: "ai/usage", element: <RequireMenu menu={AI_MENU}><AiUsagePage /></RequireMenu> },
          { path: "ai/test-runs", element: <RequireMenu menu={AI_MENU}><TestRunListPage /></RequireMenu> },
          { path: "ai/test-runs/:runNo", element: <RequireMenu menu={AI_MENU}><TestRunDetailPage /></RequireMenu> },
          // 관제센터 (13번): 최고 관리자 역할만. 메뉴 권한으로는 열리지 않고 서버도 역할을 확인한다
          { path: "ops-center", element: <Navigate to="/ops-center/ai" replace /> },
          { path: "ops-center/ai", element: <OpsOnly><AiOpsPage /></OpsOnly> },
          { path: "ops-center/ai/:runNo", element: <OpsOnly><AiRunOpsPage /></OpsOnly> },
          { path: "ops-center/system", element: <OpsOnly><SystemOpsPage /></OpsOnly> },
          { path: "ops-center/integrity", element: <OpsOnly><IntegrityOpsPage /></OpsOnly> },
          { path: "ai/docs", element: <DesignDocPage /> },   // 메뉴 권한이 아니라 서버의 도우미 목록으로 판단 (IM-1004 A)
          { path: "*", element: <NotFound /> },
        ],
      },
    ],
  },
]);

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  );
}
