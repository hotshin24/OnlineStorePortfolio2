// 가격 표기 한 곳 (구현 IM-358 A): 원화만 판매하므로 "₩199,000". 모든 쪽이 이 함수를 쓴다.
const krw = new Intl.NumberFormat("en-US", { style: "currency", currency: "KRW", maximumFractionDigits: 0 });

export function formatPrice(amount: number | null | undefined): string {
  return amount == null ? "" : krw.format(amount);
}
