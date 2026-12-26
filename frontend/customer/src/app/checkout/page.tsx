import type { Metadata } from "next";
import { CheckoutPage } from "@/components/checkout/CheckoutPage";

// 고객 07 체크아웃 (시안 checkout.html, 설계 주문서 화면, 구현 IM-490~IM-494). 줄은 브라우저 장바구니(OC-366 A),
// 금액은 서버 미리 보기(IM-490 A), 로그인이 필요하다. 서버는 껍데기만 그린다.
export const metadata: Metadata = { title: "Checkout" };

export default function Page() {
  return <CheckoutPage />;
}
