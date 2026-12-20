import type { Metadata } from "next";
import { AddressBook } from "@/components/account/AddressBook";

export const metadata: Metadata = { title: "Address Book" };

// 고객 17 내 배송지 주소록 (시안 accountAddressBook.html, 회원 배송지 1차 C-311 A, 구현 IM-955 A)
export default function Page() {
  return <AddressBook />;
}
