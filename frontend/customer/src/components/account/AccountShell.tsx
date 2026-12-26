"use client";

import { paying } from "@/lib/paying";
import { PayingNotice } from "@/components/payment/PayingNotice";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import { getMe, type MyInfo } from "@/lib/order";
import { getBalance, hasAny, type Balance } from "@/lib/points";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { useSignOut } from "@/components/layout/useSignOut";
import { SideMenu } from "@/components/layout/SideMenu";
import side from "@/components/layout/SideMenu.module.css";
import { Breadcrumb, type Crumb } from "@/components/ui/Breadcrumb";
import form from "@/components/ui/Form.module.css";
import { COUPONS_ENABLED } from "@/config/coupons";
import { POINTS } from "@/config/points";
import { INQUIRY_ENABLED } from "@/config/inquiry";
import { RECENT_ENABLED } from "@/config/recent";
import { REVIEWS_ENABLED } from "@/config/reviews";
import { TASTE_ENABLED } from "@/config/taste";
import { ALERTS_ENABLED, WISHLIST_ENABLED } from "@/config/wishlist";
import styles from "./Account.module.css";

// 고객 08 내 계정 공통 틀 (시안 .accountContainer, 구현 IM-510 A): 로그인이 필요하고(로그아웃 상태면 로그인 팝업 뒤 이 쪽으로, IM-467 A),
// 왼쪽 메뉴(공용 SideMenu, My Profile · Order and Returns · Address Book, 주소록은 C-311 A로 1차, 구현 IM-955 A)와 쪽 내용. 내 정보(GET /api/members/me)는 쪽들이 context로 함께 쓴다.
// 적립금·예치금 잔액은 메뉴를 보일지(IM-1365 A)와 Points & Credit 쪽이 함께 쓴다.
type Account = { me: MyInfo | null; reloadMe: () => Promise<void>; balance: Balance | "error" | null; reloadBalance: () => void };
const AccountContext = createContext<Account>({ me: null, reloadMe: async () => {}, balance: null, reloadBalance: () => {} });
export const useAccount = () => useContext(AccountContext);

/** 주소마다 경로 표시의 쪽 이름 */
function trail(path: string): Crumb[] {
  const base: Crumb[] = [{ label: "Home", href: "/" }, { label: "Account", href: "/account" }];
  // 반품 신청 쪽 (클레임 CL-112 A): 주문 상세 아래 한 칸 더
  const ret = path.match(/^\/account\/orders\/([^/]+)\/return$/);
  if (ret)
    return [...base, { label: "Order and Returns", href: "/account/orders" }, { label: "Order Details", href: `/account/orders/${ret[1]}` }, { label: "Request a Return" }];
  if (path.startsWith("/account/orders/")) return [...base, { label: "Order and Returns", href: "/account/orders" }, { label: "Order Details" }];
  if (path.startsWith("/account/orders")) return [...base, { label: "Order and Returns" }];
  // 상품평 (3차, IM-1351 A·1352 A)
  if (path.startsWith("/account/reviews/")) return [...base, { label: "My Reviews", href: "/account/reviews" }, { label: path.endsWith("/edit") ? "Edit Review" : "Write a Review" }];
  if (path.startsWith("/account/reviews")) return [...base, { label: "My Reviews" }];
  if (path.startsWith("/account/coupons")) return [...base, { label: "My Coupons" }];
  if (path.startsWith("/account/employee")) return [...base, { label: "Employee Verification" }];
  if (path.startsWith("/account/points")) return [...base, { label: "Points & Credit" }];
  if (path.startsWith("/account/wishlist")) return [...base, { label: "Wishlist" }];
  if (path.startsWith("/account/taste")) return [...base, { label: "My Style" }];
  if (path.startsWith("/account/alerts")) return [...base, { label: "Product Alerts" }];
  // 문의 (3차, IM-1360 A)
  if (path.startsWith("/account/inquiries/")) return [...base, { label: "My Inquiries", href: "/account/inquiries" }, { label: path.endsWith("/new") ? "Ask a Question" : decodeURIComponent(path.split("/")[3]) }];
  if (path.startsWith("/account/inquiries")) return [...base, { label: "My Inquiries" }];
  if (path.startsWith("/account/addresses")) return [...base, { label: "Address Book" }];
  if (path.startsWith("/account/edit")) return [...base, { label: "My Profile", href: "/account" }, { label: "Edit Information" }];
  if (path.startsWith("/account/delete")) return [...base, { label: "My Profile", href: "/account" }, { label: "Delete Account" }];
  return [...base, { label: "My Profile" }];
}

const MENU = [
  { href: "/account", label: "My Profile", match: (p: string) => !/^\/account\/(employee|orders|points|taste|wishlist|alerts|reviews|coupons|inquiries|addresses)/.test(p) },
  ...(TASTE_ENABLED ? [{ href: "/account/taste", label: "My Style", match: (p: string) => p.startsWith("/account/taste") }] : []),
  { href: "/account/employee", label: "Employee Verification", match: (p: string) => p.startsWith("/account/employee") },
  { href: "/account/orders", label: "Order and Returns", match: (p: string) => p.startsWith("/account/orders") },
  ...(WISHLIST_ENABLED ? [{ href: "/account/wishlist", label: "Wishlist", match: (p: string) => p.startsWith("/account/wishlist") }] : []),
  ...(RECENT_ENABLED ? [{ href: "/recent", label: "Recently Viewed", match: () => false }] : []),
  ...(ALERTS_ENABLED ? [{ href: "/account/alerts", label: "Product Alerts", match: (p: string) => p.startsWith("/account/alerts") }] : []),
  ...(REVIEWS_ENABLED ? [{ href: "/account/reviews", label: "My Reviews", match: (p: string) => p.startsWith("/account/reviews") }] : []),
  ...(COUPONS_ENABLED ? [{ href: "/account/coupons", label: "My Coupons", match: (p: string) => p.startsWith("/account/coupons") }] : []),
  ...(INQUIRY_ENABLED ? [{ href: "/account/inquiries", label: "My Inquiries", match: (p: string) => p.startsWith("/account/inquiries") }] : []),
  { href: "/account/addresses", label: "Address Book", match: (p: string) => p.startsWith("/account/addresses") },
];

// 로그인이 저절로 풀려도 쓰던 글을 지키는 쪽 (STB-97). 화면만 가리고 떼어 내지 않는다. 브라우저 저장소에는 아무것도 적지 않는다.
// 주소·전화번호·비밀번호를 적는 쪽(주소록, 내 정보, 탈퇴)은 넣지 않는다
const KEEP = /^\/account\/orders\/[^/]+\/return$/;

/** 회원이 바뀌면 처음부터 다시 그리는 것은 MemberBoundary가 한다 (STB-118) */
export function AccountShell({ children }: { children: ReactNode }) {
  const path = usePathname();
  const session = useSession();
  const { openAuth } = useShell();
  const signOut = useSignOut();
  const [me, setMe] = useState<MyInfo | null>(null);

  const reloadMe = useCallback(async () => {
    try {
      setMe(await getMe());
    } catch {
      setMe(null);
    }
  }, []);

  const [balance, setBalance] = useState<Balance | "error" | null>(null);
  const reloadBalance = useCallback(() => {
    getBalance()
      .then(setBalance)
      .catch(() => setBalance("error"));
  }, []);
  useEffect(() => {
    if (POINTS !== "off" && session.status === "signedIn") reloadBalance();
  }, [session.status, reloadBalance]);
  // 쓰는 기능을 열기 전(view)에는 잔액이나 내역이 있는 회원에게만. 확인하지 못했으면 숨기지 않는다
  const menu = MENU.filter((m) => m.href !== "/account/points" || POINTS === "on" || balance === "error" || (balance && hasAny(balance)));

  useEffect(() => {
    if (session.status === "signedOut") openAuth("login", path);
  }, [session.status, path, openAuth]);

  useEffect(() => {
    if (session.status !== "signedIn") return;
    getMe()
      .then(setMe)
      .catch(() => setMe(null));
  }, [session.status]);

  const signedIn = session.status === "signedIn";
  return (
    <div className={`container ${styles.page}`}>
      <Breadcrumb className={styles.breadcrumb} items={trail(path)} />
      {!signedIn && (
        <div className={styles.signIn}>
          {session.status === "signedOut" && paying() && <PayingNotice next={path} />}
          {session.status === "signedOut" && !paying() && (
            <>
              <p>Please sign in to see your account.</p>
              <button type="button" className={styles.btnDark} onClick={() => openAuth("login", path)}>
                Sign in
              </button>
            </>
          )}
        </div>
      )}
      {(signedIn || (session.expired && KEEP.test(path))) && (
        <div className={side.layout} style={signedIn ? undefined : { display: "none" }}>
          <SideMenu
            id="account-menu"
            toggleLabel="Your Account"
            navLabel="Account"
            heading={
              <h2 className={styles.welcome}>
                <b>Welcome {me?.nickname || me?.name || ""}</b>
                <span>Your Account</span>
              </h2>
            }
            items={menu.map((m) => ({ href: m.href, label: m.label, active: m.match(path) }))}
          >
            <button type="button" className={styles.btnDarkFull} onClick={signOut}>
              Sign out
            </button>
          </SideMenu>
          <section className={side.content}>
            {session.identityReverificationRequired && !path.startsWith("/account/edit") && (
              <div className={form.notice} role="status">
                <strong>Please verify your identity again</strong>
                Your mobile number is now registered to someone else. Verify your identity to keep using your account.{" "}
                <Link href="/account/edit#identity">Verify now</Link>
              </div>
            )}
            <AccountContext value={{ me, reloadMe, balance, reloadBalance }}>{children}</AccountContext>
          </section>
        </div>
      )}
    </div>
  );
}
