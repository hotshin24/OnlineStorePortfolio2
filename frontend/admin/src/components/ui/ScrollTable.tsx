import { useId, useEffect, useRef, useState, type ReactNode } from "react";
import table from "./Table.module.css";

/** 표가 넓을 때만 표 바깥에 가로 이동 안내를 표시한다. */
export function ScrollTable({ label, className = "", children }: { label: string; className?: string; children: ReactNode }) {
  const ref = useRef<HTMLDivElement>(null);
  const id = useId();
  const [wide, setWide] = useState(false);
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const check = () => setWide(el.scrollWidth > el.clientWidth + 1);
    const observer = new ResizeObserver(check);
    observer.observe(el);
    if (el.firstElementChild) observer.observe(el.firstElementChild);
    check();
    return () => observer.disconnect();
  }, [children]);
  return <div className={table.scrollFrame}>
    {wide && <p id={id} className={table.scrollHint}>↔ 표 안을 좌우로 밀면 끝 열까지 볼 수 있습니다. 키보드: 표에 초점을 두고 ← →</p>}
    <div ref={ref} className={`${table.wrap} ${className}`} role="region" aria-label={label} aria-describedby={wide ? id : undefined} tabIndex={0}>{children}</div>
  </div>;
}
