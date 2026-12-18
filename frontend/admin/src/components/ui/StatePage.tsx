import type { ReactNode } from "react";
import styles from "./StatePage.module.css";

// 관리자 앱 공용 안내 쪽 (관리자 18, IM-756 A): 오류·404·권한 없음이 같은 모양을 쓴다 (고객 앱 ui/StatePage와 같은 구성).
// 버튼은 actions로, 접힌 오류 내용 등은 children으로 받는다.
export function StatePage({
  code,
  title,
  text,
  actions,
  children,
  center = false,
}: {
  code?: string;
  title: string;
  text: string;
  actions?: ReactNode;
  children?: ReactNode;
  /** 메뉴 틀 밖(틀까지 실패)에서 화면 가운데에 둘 때 */
  center?: boolean;
}) {
  return (
    <section className={`${styles.state} ${center ? styles.center : ""}`} aria-labelledby="state-title">
      {code && <p className={styles.code}>{code}</p>}
      <h1 id="state-title" className={styles.title}>
        {title}
      </h1>
      <p className={styles.text}>{text}</p>
      {actions && <div className={styles.actions}>{actions}</div>}
      {children}
    </section>
  );
}
