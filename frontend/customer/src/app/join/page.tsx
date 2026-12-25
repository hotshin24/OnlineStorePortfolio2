import { LeaveReset } from "@/components/ui/LeaveReset";
import type { Metadata } from "next";
import { Suspense } from "react";
import { AuthPageForm } from "@/components/auth/AuthPageForm";
import styles from "@/components/auth/Auth.module.css";

// 고객 06 가입 (시안 #popupCreateAccount, 설계 로그인·가입 화면 ②, 구현 IM-462 A·IM-463 A·IM-464 A).
// 기본은 팝업(IM-467 A)이고, 이 주소로 바로 들어오면 같은 폼을 쪽으로 그린다. ?next=는 브라우저가 읽으므로 Suspense 안.
export const metadata: Metadata = { title: "Create an account" };

export default function Page() {
  return (
    <div className={`container ${styles.page}`}>
      <section className={styles.panel} aria-labelledby="auth-title">
        <h1 id="auth-title" className={styles.title}>
          Create an account
        </h1>
        <Suspense fallback={null}>
          <LeaveReset><AuthPageForm mode="join" /></LeaveReset>
        </Suspense>
      </section>
    </div>
  );
}
