"use client";

import Link from "next/link";
import { AI_ENABLED, useAssistantClosed } from "@/lib/ai";
import { useShell } from "./ShellProvider";
import { useSession } from "./session";
import { useBagCount } from "./bag";
import { useSignOut } from "./useSignOut";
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

/** 쇼핑 도우미 (IM-1001 A). 백엔드가 연결된 빌드에서만 보이고, 서버가 도우미를 하나도 열지 않았으면 숨긴다 */
export function AskButton() {
  const { openAi } = useShell();
  const closed = useAssistantClosed();
  // Safari는 마우스로 누른 단추에 초점을 주지 않아, 서랍을 닫을 때 돌아올 자리를 먼저 잡는다
  if (!AI_ENABLED || closed) return null;
  return (
    <button type="button" className={styles.utilityButton} aria-haspopup="dialog" onClick={(e) => (e.currentTarget.focus(), openAi("find"))}>
      Ask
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

/** 로그아웃 (구현 IM-466 A, 흐름은 useSignOut) */
function SignOutButton() {
  const signOut = useSignOut();
  return (
    <button type="button" className={styles.utilityButton} onClick={signOut}>
      Sign out
    </button>
  );
}
