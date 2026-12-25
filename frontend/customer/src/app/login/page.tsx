import { LeaveReset } from "@/components/ui/LeaveReset";
import type { Metadata } from "next";
import { Suspense } from "react";
import { AuthPageForm } from "@/components/auth/AuthPageForm";
import styles from "@/components/auth/Auth.module.css";

// 고객 06 로그인 (시안 #popupSignIn, 설계 로그인·가입 화면 ①, 구현 IM-462 A).
// 기본은 팝업(IM-467 A)이고, 이 주소로 바로 들어오면 같은 폼을 쪽으로 그린다. ?next=는 브라우저가 읽으므로 Suspense 안.
export const metadata: Metadata = { title: "Sign in" };

export default function Page() {
  return (
    <div className={`container ${styles.page}`}>
      <section className={styles.panel} aria-labelledby="auth-title">
        <h1 id="auth-title" className={styles.title}>
          Sign in
        </h1>
        <Suspense fallback={null}>
          <LeaveReset><AuthPageForm mode="login" /></LeaveReset>
        </Suspense>
      </section>
    </div>
  );
}
