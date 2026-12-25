import { LeaveReset } from "@/components/ui/LeaveReset";
import type { Metadata } from "next";
import { FindAccount } from "@/components/auth/FindAccount";
import styles from "@/components/auth/Auth.module.css";

// 고객 09 계정 찾기 (설계 로그인·가입 화면 ③, 구현 IM-517 A). 탭은 주소 해시(#email · #reset · #unlock)와 이어지고 브라우저에서 그린다.
export const metadata: Metadata = { title: "Forgotten email or password", robots: { index: false } };

export default function Page() {
  return (
    <div className={`container ${styles.page}`}>
      <section className={styles.panel} aria-labelledby="fa-title">
        <h1 id="fa-title" className={styles.title}>
          Forgotten email or password?
        </h1>
        <LeaveReset><FindAccount /></LeaveReset>
      </section>
    </div>
  );
}
