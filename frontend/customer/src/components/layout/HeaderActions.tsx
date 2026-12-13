"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { logout } from "@/lib/auth";
import { useShell } from "./ShellProvider";
import { signedOut, useSession } from "./session";
import { clearBag, useBagCount } from "./bag";
import styles from "./SiteHeader.module.css";

export function MenuToggle() {
  const { menuOpen, setMenuOpen } = useShell();
  return (
    <button
      type="button"
      className={styles.menuToggle}
      aria-expanded={menuOpen}
      aria-controls="primary-nav"
      onClick={() => setMenuOpen(!menuOpen)}
    >
      <span className={styles.srOnly}>
        {menuOpen ? "Close menu" : "Open menu"}
      </span>
      <span aria-hidden="true" className={styles.burger} />
    </button>
  );
}

export function BagButton() {
  const { setBagOpen } = useShell();
  const count = useBagCount();
  return (
    <button
      type="button"
      className={styles.utilityButton}
      aria-haspopup="dialog"
      onClick={() => setBagOpen(true)}
    >
      Bag ({count})
    </button>
  );
}

/** 로그인했으면 Account · Sign out, 아니면 Sign in (구현 IM-382 A, IM-466 A). 확인 전에는 자리만 둔다 */
export function AccountLink() {
  const { status } = useSession();
  if (status === "signedIn")
    return (
      <>
        <Link href="/account">Account</Link>
        <SignOutButton />
      </>
    );
  if (status === "signedOut") return <SignInLink />;
  return <span className={styles.accountPending} aria-hidden="true">Sign in</span>;
}

/** Sign in: 팝업을 연다 (구현 IM-467 A). 주소는 /login이라 새 탭으로 열면 쪽으로 보인다 */
function SignInLink() {
  const { openAuth } = useShell();
  return (
    <a
      href="/login"
      onClick={(e) => {
        if (e.metaKey || e.ctrlKey || e.shiftKey) return;
        e.preventDefault();
        openAuth("login");
      }}
    >
      Sign in
    </a>
  );
}

/** 로그아웃 (구현 IM-466 A): 로그아웃 API → 로그인 상태 비움 → 장바구니 비움(주문 OC-368 A) → 메인으로 */
function SignOutButton() {
  const router = useRouter();
  return (
    <button
      type="button"
      className={styles.utilityButton}
      onClick={async () => {
        try {
          await logout();
        } catch {
          // 이미 끝난 토큰이어도 화면은 로그아웃
        }
        signedOut();
        clearBag();
        router.push("/");
      }}
    >
      Sign out
    </button>
  );
}
