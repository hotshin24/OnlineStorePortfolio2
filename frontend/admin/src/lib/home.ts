import { adminCall } from "./api";

// 관리자 홈 (관리자 29, IM-938~IM-942): 할 일 건수·주문 처리 현황·최근 발송 실패. 숫자·코드만이라 열람 사유 없음
export type Todo = { baseDt: string; roleNms: string | null; counts: Record<string, number> };
export type FlowRow = { flowDt: string; paidOrderCnt: number; shippedCnt: number; deliveredItemCnt: number; confirmedItemCnt: number };
export type FailedSends = { days: number; totalCnt: number; items: Record<string, unknown>[] };

export const fetchTodo = () => adminCall<Todo>("/api/admin/home/todo");
export const fetchOrderFlow = (days = 30) => adminCall<FlowRow[]>(`/api/admin/home/order-flow?days=${days}`);
export const fetchFailedSends = () => adminCall<FailedSends>("/api/admin/home/failed-sends");

/** 할 일 칸: 서버 코드 → 묶음·이름·여는 목록 (오늘 날짜가 필요한 칸은 함수) */
export const TODO_GROUPS: { name: string; items: { key: string; label: string; to: (today: string) => string }[] }[] = [
  { name: "주문", items: [
    { key: "PAYMENT_PENDING", label: "결제 대기", to: () => "/orders?status=PAYMENT_PENDING" },
    { key: "SUPPLY_OVERDUE", label: "공급 기한 지남", to: () => "/orders/supply-deadlines" },
    { key: "TRANSFER_SHORTAGE", label: "부족 도착 확정", to: () => "/orders/transfer-shortages" },   // STB-109, IM-1598 A
    { key: "ORDER_SHIPPED", label: "배송 중", to: () => "/orders?status=SHIPPED" },
    { key: "RETURN_WAITING", label: "반품 도착 대기", to: () => "/returns" },   // 관리자 35 IM-958 A
  ] },
  { name: "출고", items: [
    { key: "SHIPMENT_READY", label: "출고 대기", to: () => "/shipments?status=READY&openOnly=true" },
    { key: "SHIPMENT_WAITING_STOCK", label: "재고 입고 대기", to: () => "/shipments?status=WAITING_STOCK&openOnly=true" },
    { key: "SHIPMENT_WAREHOUSE_WORKING", label: "창고 작업 중", to: () => "/shipments?status=WAREHOUSE_WORKING&openOnly=true" },
    { key: "SHIPMENT_HOLD", label: "출고 보류", to: () => "/shipments?holdOnly=true&openOnly=true" },
  ] },
  { name: "결제·환불", items: [
    { key: "REFUND_DUE", label: "환불 기한 오늘까지", to: (d) => `/refund-requests?dueBy=${d}` },
    { key: "PAYMENT_EXCEPTION", label: "결제 예외 미처리", to: () => "/payment-exceptions" },
  ] },
  { name: "재고·상품", items: [
    { key: "STOCK_EXCEPTION", label: "재고 예외 확인 중", to: () => "/stock-exceptions?status=CHECKING" },
    { key: "STYLE_INSPECTION", label: "상품 심사 대기", to: () => "/products/styles?status=REVIEW_REQUESTED" },
    { key: "STYLE_REVISION", label: "수정 심사 대기", to: () => "/products/styles?status=MODIFICATION_REQUESTED" },
    { key: "PRICE_APPROVAL", label: "가격 결재 대기", to: () => "/products/price-changes?waitingForMe=true" },
  ] },
];
