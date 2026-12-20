import type { Metadata } from "next";
import { Suspense } from "react";
import { SocialCallback } from "@/components/auth/SocialCallback";
import { Loading } from "@/components/ui/Loading";
import styles from "@/components/auth/Auth.module.css";

// 고객 15 소셜 로그인 돌아오는 쪽 (구현 IM-925 A·IM-928 A). 제공자가 code·state를 붙여 이 주소로 보낸다.
// 인가 코드가 다른 사이트로 새지 않게 referrer를 보내지 않는다.
export const metadata: Metadata = {
  title: "Signing in",
  robots: { index: false },
  referrer: "no-referrer",
};

export default function Page() {
  return (
    <div className={`container ${styles.page}`}>
      <section className={styles.panel} aria-labelledby="cb-title">
        <h1 id="cb-title" className={styles.title}>
          Signing in
        </h1>
        <Suspense fallback={<Loading />}>
          <SocialCallback />
        </Suspense>
      </section>
    </div>
  );
}
