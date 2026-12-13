"use client";

import { useRouter } from "next/navigation";
import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import { SORT_OPTIONS, type ProductSort } from "@/lib/product";
import styles from "./SortSelect.module.css";

// 정렬 고르기 (구현 IM-399 B): 시안 .selectComponent.sort 모양을 직접 만든 드롭다운.
// 접근성은 WAI-ARIA "select-only combobox" 방식: 버튼(role=combobox)이 초점을 갖고 aria-activedescendant로 옵션을 가리킨다.
// 키: ↓/↑ 이동(닫혀 있으면 엶), Home/End, Enter·Space 고름, Esc 닫음, Tab은 고르지 않고 닫음. 고르면 주소(?sort=)를 바꾼다.
export function SortSelect({ value, hrefs }: { value: ProductSort; hrefs: Record<ProductSort, string> }) {
  const router = useRouter();
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(() => SORT_OPTIONS.findIndex((o) => o.value === value));
  const boxRef = useRef<HTMLDivElement>(null);
  const buttonRef = useRef<HTMLButtonElement>(null);
  const id = useId();
  const current = SORT_OPTIONS.find((o) => o.value === value) ?? SORT_OPTIONS[0];

  // 바깥을 누르면 닫는다
  useEffect(() => {
    if (!open) return;
    const close = (e: PointerEvent) => {
      if (!boxRef.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", close);
    return () => document.removeEventListener("pointerdown", close);
  }, [open]);

  function openList() {
    setActive(SORT_OPTIONS.findIndex((o) => o.value === value));
    setOpen(true);
  }

  function choose(i: number) {
    setOpen(false);
    buttonRef.current?.focus();
    const next = SORT_OPTIONS[i].value;
    if (next !== value) router.push(hrefs[next], { scroll: false });
  }

  function onKeyDown(e: KeyboardEvent<HTMLButtonElement>) {
    const last = SORT_OPTIONS.length - 1;
    switch (e.key) {
      case "ArrowDown":
        e.preventDefault();
        if (!open) openList();
        else setActive((a) => Math.min(a + 1, last));
        break;
      case "ArrowUp":
        e.preventDefault();
        if (!open) openList();
        else setActive((a) => Math.max(a - 1, 0));
        break;
      case "Home":
        if (open) {
          e.preventDefault();
          setActive(0);
        }
        break;
      case "End":
        if (open) {
          e.preventDefault();
          setActive(last);
        }
        break;
      case "Enter":
      case " ":
        e.preventDefault();
        if (open) choose(active);
        else openList();
        break;
      case "Escape":
        if (open) {
          e.preventDefault();
          setOpen(false);
        }
        break;
      case "Tab":
        setOpen(false);
        break;
    }
  }

  return (
    <div ref={boxRef} className={`${styles.box} ${open ? styles.open : ""}`}>
      <span id={`${id}-label`} className={styles.label}>
        Sort by
      </span>
      <button
        ref={buttonRef}
        type="button"
        role="combobox"
        className={styles.button}
        aria-labelledby={`${id}-label ${id}-value`}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={`${id}-list`}
        aria-activedescendant={open ? `${id}-opt-${active}` : undefined}
        onClick={() => (open ? setOpen(false) : openList())}
        onKeyDown={onKeyDown}
      >
        <span id={`${id}-value`}>{current.label}</span>
      </button>
      <ul id={`${id}-list`} role="listbox" aria-labelledby={`${id}-label`} className={styles.list} hidden={!open}>
        {SORT_OPTIONS.map((o, i) => (
          <li
            key={o.value}
            id={`${id}-opt-${i}`}
            role="option"
            aria-selected={o.value === value}
            className={i === active ? styles.active : undefined}
            onPointerEnter={() => setActive(i)}
            onClick={() => choose(i)}
          >
            {o.label}
          </li>
        ))}
      </ul>
    </div>
  );
}
