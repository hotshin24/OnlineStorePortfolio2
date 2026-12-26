import { useId, useRef, type ReactNode } from "react";
import styles from "./Table.module.css";

/** 표 자체만 이동한다. 끝 열은 터치·키보드·단추로 모두 확인할 수 있다. */
export function ScrollTable({ label, children, className = "" }: { label: string; children: ReactNode; className?: string }) {
  const ref = useRef<HTMLDivElement>(null);
  const id = useId();
  const move = (end: boolean) => {
    const box = ref.current;
    if (box) box.scrollLeft = end ? box.scrollWidth - box.clientWidth : 0;
  };
  return <div className={styles.scrollTable}>
    <div className={styles.scrollTools}>
      <span id={id}>표를 좌우로 밀어 모든 열을 확인하세요. 표에 초점을 두고 ← →, Home·End 키로 이동할 수 있습니다.</span>
      <button type="button" onClick={() => move(false)}>처음 열 보기</button>
      <button type="button" onClick={() => move(true)}>끝 열 보기</button>
    </div>
    <div ref={ref} className={`${styles.wrap} ${className}`} role="group" aria-label={label} aria-describedby={id} tabIndex={0}
      onKeyDown={(event) => {
        if (event.target !== event.currentTarget) return;
        if (event.key === "Home" || event.key === "End") {
          event.preventDefault();
          move(event.key === "End");
        }
      }}>{children}</div>
  </div>;
}
