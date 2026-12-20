"use client";

import { usePathname } from "next/navigation";
import { useEffect, useRef } from "react";
import { useShell } from "@/components/layout/ShellProvider";
import { JoinForm } from "./JoinForm";
import { LoginForm } from "./LoginForm";
import styles from "./AuthPopup.module.css";

// 로그인·가입 팝업 (시안 #popupSignIn·#popupCreateAccount, 구현 IM-467 A). 헤더 Sign in, 장바구니 Checkout,
// 가입 이미 회원 안내 등이 useShell().openAuth로 연다. 다른 쪽으로 이동하면(약관 보기, Unlock 등) 닫는다.
export function AuthPopup() {
  const { auth, closeAuth } = useShell();
  const ref = useRef<HTMLDialogElement>(null);
  const pathname = usePathname();
  const opened = useRef(pathname);

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (auth && !d.open) {
      opened.current = pathname;
      d.showModal();
    }
    if (!auth && d.open) d.close();
    // pathname은 아래 효과가 본다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [auth]);

  useEffect(() => {
    if (auth && pathname !== opened.current) closeAuth();
  }, [pathname, auth, closeAuth]);

  const title = auth?.mode === "join" ? "Create an account" : "Sign in";
  return (
    <dialog
      ref={ref}
      className={styles.popup}
      aria-labelledby="auth-popup-title"
      onClose={closeAuth}
      onClick={(e) => {
        if (e.target === e.currentTarget) closeAuth(); // 바깥(뒤 가림막) 누르면 닫음
      }}
    >
      {auth && (
        <div className={styles.inner}>
          <button
            type="button"
            className={styles.close}
            aria-label="Close"
            onClick={closeAuth}
          />
          <h2 id="auth-popup-title" className={styles.title}>
            {title}
          </h2>
          {auth.mode === "join" ? (
            <JoinForm key={auth.social ? "join-social" : "join"} next={auth.next} modal social={!!auth.social} />
          ) : (
            <LoginForm key="login" next={auth.next} modal />
          )}
        </div>
      )}
    </dialog>
  );
}
