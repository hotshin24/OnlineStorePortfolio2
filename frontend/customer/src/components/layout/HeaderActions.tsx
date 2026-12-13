"use client";

import Link from "next/link";
import { useShell } from "./ShellProvider";
import { useSession } from "./session";
import { useBagCount } from "./bag";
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

/** 로그인했으면 Account, 아니면 Sign in (구현 IM-382 A). 확인 전에는 자리만 둔다 */
export function AccountLink() {
  const { status } = useSession();
  if (status === "signedIn") return <Link href="/account">Account</Link>;
  if (status === "signedOut") return <Link href="/login">Sign in</Link>;
  return <span className={styles.accountPending} aria-hidden="true">Sign in</span>;
}
