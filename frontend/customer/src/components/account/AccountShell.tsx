"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react";
import { getMe, type MyInfo } from "@/lib/order";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { useSignOut } from "@/components/layout/useSignOut";
import { Breadcrumb, type Crumb } from "@/components/ui/Breadcrumb";
import form from "@/components/ui/Form.module.css";
import styles from "./Account.module.css";

// 고객 08 내 계정 공통 틀 (시안 .accountContainer, 구현 IM-510 A): 로그인이 필요하고(로그아웃 상태면 로그인 팝업 뒤 이 쪽으로, IM-467 A),
// 왼쪽 메뉴(My Profile · Order and Returns, Address Book은 주소록 2차라 뺌)와 쪽 내용. 내 정보(GET /api/members/me)는 쪽들이 context로 함께 쓴다.
type Account = { me: MyInfo | null; reloadMe: () => Promise<void> };
const AccountContext = createContext<Account>({ me: null, reloadMe: async () => {} });
export const useAccount = () => useContext(AccountContext);

/** 주소마다 경로 표시의 쪽 이름 */
function trail(path: string): Crumb[] {
  const base: Crumb[] = [{ label: "Home", href: "/" }, { label: "Account", href: "/account" }];
  if (path.startsWith("/account/orders/")) return [...base, { label: "Order and Returns", href: "/account/orders" }, { label: "Order Details" }];
  if (path.startsWith("/account/orders")) return [...base, { label: "Order and Returns" }];
  if (path.startsWith("/account/edit")) return [...base, { label: "My Profile", href: "/account" }, { label: "Edit Information" }];
  if (path.startsWith("/account/delete")) return [...base, { label: "My Profile", href: "/account" }, { label: "Delete Account" }];
  return [...base, { label: "My Profile" }];
}

const MENU = [
  { href: "/account", label: "My Profile", match: (p: string) => !p.startsWith("/account/orders") },
  { href: "/account/orders", label: "Order and Returns", match: (p: string) => p.startsWith("/account/orders") },
];

export function AccountShell({ children }: { children: ReactNode }) {
  const path = usePathname();
  const session = useSession();
  const { openAuth } = useShell();
  const signOut = useSignOut();
  const [me, setMe] = useState<MyInfo | null>(null);
  const [menuOpen, setMenuOpen] = useState(false);

  const reloadMe = useCallback(async () => {
    try {
      setMe(await getMe());
    } catch {
      setMe(null);
    }
  }, []);

  useEffect(() => {
    if (session.status === "signedOut") openAuth("login", path);
  }, [session.status, path, openAuth]);

  useEffect(() => {
    if (session.status !== "signedIn") return;
    getMe()
      .then(setMe)
      .catch(() => setMe(null));
  }, [session.status]);

  return (
    <div className={`container ${styles.page}`}>
      <Breadcrumb className={styles.breadcrumb} items={trail(path)} />
      {session.status !== "signedIn" ? (
        <div className={styles.signIn}>
          {session.status === "signedOut" && (
            <>
              <p>Please sign in to see your account.</p>
              <button type="button" className={styles.btnDark} onClick={() => openAuth("login", path)}>
                Sign in
              </button>
            </>
          )}
        </div>
      ) : (
        <div className={styles.layout}>
          <aside className={styles.aside}>
            <button
              type="button"
              className={styles.menuToggle}
              aria-expanded={menuOpen}
              aria-controls="account-menu"
              onClick={() => setMenuOpen(!menuOpen)}
            >
              Your Account
            </button>
            <div id="account-menu" className={`${styles.menu} ${menuOpen ? styles.menuOpen : ""}`}>
              <h2 className={styles.welcome}>
                <b>Welcome {me?.nickname || me?.name || ""}</b>
                <span>Your Account</span>
              </h2>
              <nav aria-label="Account">
                <ul className={styles.nav}>
                  {MENU.map((m) => (
                    <li key={m.href} className={m.match(path) ? styles.active : undefined}>
                      <Link href={m.href} aria-current={m.match(path) ? "page" : undefined} onClick={() => setMenuOpen(false)}>
                        {m.label}
                      </Link>
                    </li>
                  ))}
                </ul>
              </nav>
              <button type="button" className={styles.btnDarkFull} onClick={signOut}>
                Sign out
              </button>
            </div>
          </aside>
          <section className={styles.content}>
            {session.identityReverificationRequired && !path.startsWith("/account/edit") && (
              <div className={form.notice} role="status">
                <strong>Please verify your identity again</strong>
                Your mobile number is now registered to someone else. Verify your identity to keep using your account.{" "}
                <Link href="/account/edit#identity">Verify now</Link>
              </div>
            )}
            <AccountContext value={{ me, reloadMe }}>{children}</AccountContext>
          </section>
        </div>
      )}
    </div>
  );
}
