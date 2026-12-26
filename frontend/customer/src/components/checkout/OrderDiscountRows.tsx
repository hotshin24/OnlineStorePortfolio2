import { saleOnly } from "@/lib/order";
import { MinusRow } from "./MinusRow";

type Amounts = { promotionDiscountAmt?: number; gradeDiscountAmt?: number; employeeDiscountAmt?: number; couponDiscountAmt?: number; pointUsedAmt?: number; depositUsedAmt?: number };
/** 미리 보기와 저장된 주문 모두 서버의 출처별 금액을 그대로 보인다. */
export function OrderDiscountRows({ amounts: a, paymentDiscount }: { amounts: Amounts; paymentDiscount?: number | null }) {
  return <>
    <MinusRow label="Sale discount" amt={saleOnly(a.promotionDiscountAmt, paymentDiscount ?? undefined)} />
    <MinusRow label="Payment discount" amt={paymentDiscount} />
    <MinusRow label="Member discount" amt={a.gradeDiscountAmt} />
    <MinusRow label="Employee discount" amt={a.employeeDiscountAmt} />
    <MinusRow label="Coupons" amt={a.couponDiscountAmt} />
    <MinusRow label="Points" amt={a.pointUsedAmt} />
    <MinusRow label="Store credit" amt={a.depositUsedAmt} />
  </>;
}
