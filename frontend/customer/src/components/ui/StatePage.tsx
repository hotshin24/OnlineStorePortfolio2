import type { ReactNode } from "react";
import styles from "./StatePage.module.css";

// 공용 안내 쪽 (고객 12, IM-749~IM-752): 404·오류 쪽이 같은 모양을 쓴다.
// 서버·클라이언트 컴포넌트 모두에서 쓸 수 있게 상태를 두지 않는다. 버튼은 children으로 받는다 (Button.module.css).
export function StatePage({
  code,
  title,
  text,
  actions,
  children,
}: {
  code?: string;
  title: string;
  text: string;
  actions: ReactNode;
  children?: ReactNode;
}) {
  return (
    <>
      <section className={`container ${styles.state}`} aria-labelledby="state-title">
        {code && <p className={styles.code}>{code}</p>}
        <h1 id="state-title" className={styles.title}>
          {title}
        </h1>
        <p className={styles.text}>{text}</p>
        <div className={styles.actions}>{actions}</div>
      </section>
      {children}
    </>
  );
}
