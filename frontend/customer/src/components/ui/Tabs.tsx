"use client";

import { useRef, type KeyboardEvent, type ReactNode } from "react";
import styles from "./Tabs.module.css";

// 공용 탭 (프론트엔드 공통 규칙, 고객 09에서 새로 만듦). 모양은 상품 목록 성별 탭(15px 700, 고른 탭 밑줄 3px #333)과 같다.
// WAI-ARIA tabs: 화살표 ←/→·Home/End로 탭을 옮기면 바로 고른다(자동 선택). 고른 탭 상태는 부르는 쪽이 갖는다(주소 해시 등).
export type Tab = { id: string; label: string };

type Props = {
  label: string;
  tabs: Tab[];
  value: string;
  onChange: (id: string) => void;
  /** 탭 버튼·패널 id 앞부분 */
  idPrefix: string;
};

export function Tabs({ label, tabs, value, onChange, idPrefix }: Props) {
  const refs = useRef<(HTMLButtonElement | null)[]>([]);

  function onKeyDown(e: KeyboardEvent, i: number) {
    const last = tabs.length - 1;
    const to =
      e.key === "ArrowRight" ? (i === last ? 0 : i + 1)
      : e.key === "ArrowLeft" ? (i === 0 ? last : i - 1)
      : e.key === "Home" ? 0
      : e.key === "End" ? last
      : -1;
    if (to < 0) return;
    e.preventDefault();
    onChange(tabs[to].id);
    refs.current[to]?.focus();
  }

  return (
    <div className={styles.tabs} role="tablist" aria-label={label}>
      {tabs.map((t, i) => {
        const on = t.id === value;
        return (
          <button
            key={t.id}
            ref={(el) => {
              refs.current[i] = el;
            }}
            type="button"
            role="tab"
            id={`${idPrefix}-tab-${t.id}`}
            aria-selected={on}
            aria-controls={`${idPrefix}-panel-${t.id}`}
            tabIndex={on ? 0 : -1}
            onClick={() => onChange(t.id)}
            onKeyDown={(e) => onKeyDown(e, i)}
          >
            {t.label}
          </button>
        );
      })}
    </div>
  );
}

/** 탭 패널: 고르지 않은 패널은 hidden */
export function TabPanel({ id, idPrefix, active, children }: { id: string; idPrefix: string; active: boolean; children: ReactNode }) {
  return (
    <div
      role="tabpanel"
      id={`${idPrefix}-panel-${id}`}
      aria-labelledby={`${idPrefix}-tab-${id}`}
      hidden={!active}
      tabIndex={0}
      className={styles.panel}
    >
      {children}
    </div>
  );
}
