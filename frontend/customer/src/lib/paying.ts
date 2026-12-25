// 결제 결과를 기다리는 중인 주문. 로그인이 끊겼다 이어져도 다시 결제하라고 하지 않고 주문 상세에서 결과를 보게 한다.
// 회원 번호와 함께 이 탭에만 두고 한 번 쓰고 지운다.
const KEY = "monowave.paying";
const KEEP_MS = 60 * 60 * 1000;

export function setPaying(orderNo: string | null, paymentNo?: string, owner?: string): void {
  try {
    if (orderNo) sessionStorage.setItem(KEY, JSON.stringify({ orderNo, paymentNo, owner, at: Date.now() }));
    else sessionStorage.removeItem(KEY);
  } catch {
    // 저장소를 못 쓰는 브라우저
  }
}

function read(): { orderNo: string; paymentNo?: string; owner?: string } | null {
  try {
    const v = JSON.parse(sessionStorage.getItem(KEY) ?? "null");
    return typeof v?.orderNo === "string" && Date.now() - v.at < KEEP_MS ? v : null;
  } catch {
    return null;
  }
}

export const paying = (): string | null => read()?.orderNo ?? null;
export const payingPayment = (): string | null => read()?.paymentNo ?? null;

/** 로그인한 회원의 것이 아니면 지운다 */
export function keepPayingFor(owner: string | undefined): void {
  const v = read();
  if (v && v.owner !== owner) setPaying(null);
}

/** 로그인이 끝난 뒤 갈 곳: 결제를 보내다 로그아웃된 회원이면 그 주문 상세(결제 확인), 아니면 가려던 곳 */
export function afterSignIn(next: string | null): string | null {
  const v = read();
  if (!v) return next;
  setPaying(null);
  return `/account/orders/${encodeURIComponent(v.orderNo)}${v.paymentNo ? `?payment=${encodeURIComponent(v.paymentNo)}` : ""}`;
}
