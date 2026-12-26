import type { ReactNode } from "react";
import styles from "./Page.module.css";
import split from "./Split.module.css";

/** 구역 카드: 제목 줄 오른쪽에 [편집] 등 단추 (공용, 관리자 10에서 옮김) */
export function SectionCard({ title, tools, children }: { title: ReactNode; tools?: ReactNode; children: ReactNode }) {
  return (
    <section className={styles.card}>
      <div className={split.cardHead}>
        <h2>{title}</h2>
        {tools && <div className={styles.rowTools}>{tools}</div>}
      </div>
      <div className={styles.gapTop}>{children}</div>
    </section>
  );
}

/** 목록 + 상세 두 칸 */
export function SplitView({ list, detail }: { list: ReactNode; detail: ReactNode }) {
  return (
    <div className={split.grid}>
      <section aria-label="목록">{list}</section>
      <section aria-label="상세" className={split.detail} aria-live="polite">
        {detail}
      </section>
    </div>
  );
}
