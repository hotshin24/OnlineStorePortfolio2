import { useState, type PointerEvent as ReactPointerEvent, type KeyboardEvent } from "react";
import styles from "./Table.module.css";

// 열 너비 조절 (새 공용, 관리자 02 뒤 사용자 지시 "목록 컬럼을 크기 조절 할 수 있게 해줘").
// 표는 table-layout fixed + <colgroup>(Table.module.css fixed). 너비 상태는 lib/useColumnWidths.
/** 머리줄 칸(th) 안 오른쪽 끝의 손잡이. 끌기·←/→(10px)·두 번 눌러 처음 너비 */
export function ColumnResizer({ label, width, onResize, onReset }: { label: string; width: number; onResize: (px: number) => void; onReset: () => void }) {
  const [dragging, setDragging] = useState(false);
  const down = (e: ReactPointerEvent<HTMLSpanElement>) => {
    e.preventDefault();
    const startX = e.clientX;
    const startW = width;
    const el = e.currentTarget;
    el.setPointerCapture(e.pointerId);
    setDragging(true);
    const move = (ev: PointerEvent) => onResize(startW + ev.clientX - startX);
    const up = () => {
      setDragging(false);
      el.removeEventListener("pointermove", move);
      el.removeEventListener("pointerup", up);
      el.removeEventListener("pointercancel", up);
    };
    el.addEventListener("pointermove", move);
    el.addEventListener("pointerup", up);
    el.addEventListener("pointercancel", up);
  };
  const key = (e: KeyboardEvent<HTMLSpanElement>) => {
    if (e.key === "ArrowLeft" || e.key === "ArrowRight") {
      e.preventDefault();
      onResize(width + (e.key === "ArrowRight" ? 10 : -10));
    } else if (e.key === "Enter") {
      e.preventDefault();
      onReset();
    }
  };
  return (
    <span
      role="separator"
      aria-orientation="vertical"
      aria-label={`${label} 열 너비 (←/→, Enter는 처음 너비)`}
      aria-valuenow={width}
      tabIndex={0}
      className={`${styles.resizer} ${dragging ? styles.resizing : ""}`}
      onPointerDown={down}
      onKeyDown={key}
      onDoubleClick={onReset}
    />
  );
}
