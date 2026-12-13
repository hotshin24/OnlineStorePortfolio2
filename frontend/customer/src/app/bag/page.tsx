import type { Metadata } from "next";
import { BagPage } from "@/components/bag/BagPage";

// 고객 05 장바구니 (시안 cartFull.html, 구현 IM-450~IM-453). 1차는 브라우저 장바구니라 (주문 OC-366 A)
// 담긴 줄은 localStorage에서 읽고 상품 정보는 브라우저가 API로 다시 읽는다 (OC-369 A). 서버는 껍데기만 그린다.
export const metadata: Metadata = { title: "My Bag" };

export default function Page() {
  return <BagPage />;
}
