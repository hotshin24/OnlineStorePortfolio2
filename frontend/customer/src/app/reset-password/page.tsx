import type { Metadata } from "next";
import { ResetPasswordForm } from "@/components/auth/ResetPasswordForm";
import { LeaveReset } from "@/components/ui/LeaveReset";
import styles from "@/components/auth/Auth.module.css";

// 고객 09 재설정 링크 도착 쪽 (시안 #popupNewPassword, 구현 IM-518 A). 링크 주소는 백엔드 설정값 shop.member.password-reset.url.
// /account 아래에 두면 로그인을 요구하는 내 계정 틀(AccountShell)이 감싸므로 /reset-password에 둔다.
export const metadata: Metadata = { title: "Create new password", robots: { index: false }, referrer: "no-referrer" };

export default function Page() {
  return (
    <div className={`container ${styles.page}`}>
      <section className={styles.panel} aria-labelledby="rp-title">
        <h1 id="rp-title" className={styles.title}>
          Create new password
        </h1>
        <LeaveReset><ResetPasswordForm /></LeaveReset>
      </section>
    </div>
  );
}
