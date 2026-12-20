"use client";

import { usePathname } from "next/navigation";
import { useEffect, useRef, useSyncExternalStore } from "react";
import { useShell } from "@/components/layout/ShellProvider";
import { JoinForm } from "./JoinForm";
import { LoginForm } from "./LoginForm";
import styles from "./AuthPopup.module.css";

// 로그인·가입 팝업 (시안 #popupSignIn·#popupCreateAccount, 구현 IM-467 A). 헤더 Sign in, 장바구니 Checkout,
// 가입 이미 회원 안내 등이 useShell().openAuth로 연다. 다른 쪽으로 이동하면(약관 보기, Unlock 등) 닫는다.
const noop = () => () => {};

export function AuthPopup() {
  // 하이드레이션 동안은 서버처럼 "아직 안 붙음"으로 그린다. 이 팝업은 Suspense 안이라 늦게 붙는데,
  // 그 사이 내 계정·체크아웃이 로그인 팝업을 열면 서버(빈 창)와 브라우저(열린 창)가 달라 React #418이 났다
  const hydrated = useSyncExternalStore(noop, () => true, () => false);
  const { auth, closeAuth } = useShell();
  const ref = useRef<HTMLDialogElement>(null);
  const pathname = usePathname();
  const opened = useRef(pathname);

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (auth && hydrated && !d.open) {
      opened.current = pathname;
      d.showModal();
    }
    if (!auth && d.open) d.close();
    // pathname은 아래 효과가 본다
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [auth, hydrated]);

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
      {auth && hydrated && (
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
