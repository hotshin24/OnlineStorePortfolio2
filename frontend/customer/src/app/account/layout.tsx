import type { Metadata } from "next";
import { Suspense, type ReactNode } from "react";
import { AccountShell } from "@/components/account/AccountShell";

// 고객 08 내 계정 (시안 account*.html, 설계 회원계정·주문목록·주문상세 화면, 구현 IM-510~IM-516). 로그인이 필요해 내용은 클라이언트에서 그린다.
// 틀이 주소(usePathname)를 읽으므로 Suspense 안에 둔다 (Cache Components)
export const metadata: Metadata = { title: "Account", robots: { index: false } };

export default function AccountLayout({ children }: { children: ReactNode }) {
  return (
    <Suspense fallback={<div className="container" />}>
      <AccountShell>{children}</AccountShell>
    </Suspense>
  );
}
