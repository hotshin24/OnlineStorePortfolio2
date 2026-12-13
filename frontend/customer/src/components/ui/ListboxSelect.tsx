"use client";

import { useEffect, useId, useRef, useState, type KeyboardEvent, type Ref } from "react";
import styles from "./ListboxSelect.module.css";

// 시안 .selectComponent 드롭다운 (정렬 IM-399 B, 카드 사이즈). 1px 테두리 40px 상자 + 테두리 위에 떠 있는 라벨 + 꺾쇠.
// 열리면 상자 안 값 글자를 감추고 목록을 상자 테두리에 이어 펼친다. 고른 값은 진하게, 나머지는 회색, 마우스를 올린 줄은 밑줄.
// direction "down": 아래로 열림(목록 격자·정렬), "up": 위로 열림(가로 줄 카드, 라벨은 아래 테두리로 내려감) — 시안 값 그대로.
// 접근성: WAI-ARIA select-only combobox. 키 ↓/↑(닫혀 있으면 엶)·Home/End·Enter/Space·Esc·Tab, 고를 수 없는 줄은 건너뜀.

export type ListboxOption = { value: string; label: string; disabled?: boolean };

type Props = {
  label: string;
  options: ListboxOption[];
  value: string | null;
  onChange: (value: string) => void;
  placeholder?: string;
  direction?: "down" | "up";
  disabled?: boolean;
  className?: string;
  buttonRef?: Ref<HTMLButtonElement>;
};

export function ListboxSelect({ label, options, value, onChange, placeholder = "Select", direction = "down", disabled, className, buttonRef }: Props) {
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const boxRef = useRef<HTMLDivElement>(null);
  const id = useId();
  const current = options.find((o) => o.value === value);
  const enabled = options.map((o, i) => (o.disabled ? -1 : i)).filter((i) => i >= 0);

  useEffect(() => {
    if (!open) return;
    const close = (e: PointerEvent) => {
      if (!boxRef.current?.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener("pointerdown", close);
    return () => document.removeEventListener("pointerdown", close);
  }, [open]);

  function openList() {
    if (disabled || enabled.length === 0) return;
    const sel = options.findIndex((o) => o.value === value && !o.disabled);
    setActive(sel >= 0 ? sel : enabled[0]);
    setOpen(true);
  }

  function choose(i: number) {
    if (options[i]?.disabled) return;
    setOpen(false);
    onChange(options[i].value);
  }

  function step(dir: 1 | -1) {
    const pos = enabled.indexOf(active);
    const next = enabled[Math.min(Math.max(pos + dir, 0), enabled.length - 1)];
    if (next != null) setActive(next);
  }

  function onKeyDown(e: KeyboardEvent<HTMLButtonElement>) {
    switch (e.key) {
      case "ArrowDown":
        e.preventDefault();
        if (!open) openList();
        else step(1);
        break;
      case "ArrowUp":
        e.preventDefault();
        if (!open) openList();
        else step(-1);
        break;
      case "Home":
        if (open) {
          e.preventDefault();
          setActive(enabled[0]);
        }
        break;
      case "End":
        if (open) {
          e.preventDefault();
          setActive(enabled[enabled.length - 1]);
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

  const cls = [styles.box, direction === "up" ? styles.up : styles.down, open ? styles.open : "", disabled ? styles.disabled : "", className ?? ""].join(" ");
  return (
    <div ref={boxRef} className={cls}>
      <span id={`${id}-label`} className={styles.label}>
        {label}
      </span>
      <button
        ref={buttonRef}
        type="button"
        role="combobox"
        className={styles.button}
        disabled={disabled}
        aria-labelledby={`${id}-label ${id}-value`}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={`${id}-list`}
        aria-activedescendant={open ? `${id}-opt-${active}` : undefined}
        onClick={() => (open ? setOpen(false) : openList())}
        onKeyDown={onKeyDown}
      >
        <span id={`${id}-value`} className={styles.value}>
          {current?.label ?? placeholder}
        </span>
      </button>
      <ul id={`${id}-list`} role="listbox" aria-labelledby={`${id}-label`} className={styles.list} hidden={!open}>
        {options.map((o, i) => (
          <li
            key={o.value}
            id={`${id}-opt-${i}`}
            role="option"
            aria-selected={o.value === value}
            aria-disabled={o.disabled || undefined}
            className={i === active ? styles.active : undefined}
            onPointerEnter={() => !o.disabled && setActive(i)}
            onClick={() => choose(i)}
          >
            {o.label}
          </li>
        ))}
      </ul>
    </div>
  );
}
