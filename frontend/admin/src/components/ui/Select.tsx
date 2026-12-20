import { useEffect, useEffectEvent, useId, useLayoutEffect, useRef, useState, type KeyboardEvent } from "react";
import styles from "./Select.module.css";

// 드롭다운 (새 공용, 관리자 31 IM-948 B): 쇼핑몰 components/ui/ListboxSelect의 동작을 관리자 입력 칸 크기로 옮김. 기본 <select>는 쓰지 않는다.
// 목록은 화면 기준(fixed)으로 상자 아래에 붙여 띄워 창·표·가로 스크롤 상자 안에서도 잘리지 않고, 아래가 모자라면 위로 펼친다.
// 쪽이 굴러가면 따라가고 창 크기가 바뀌면 닫는다. 접근성: WAI-ARIA select-only combobox. 키 ↓/↑(닫혀 있으면 엶)·Home/End·Enter/Space·Esc·Tab,
// 글자를 누르면 그 글자로 시작하는 줄로. 고를 수 없는 줄은 건너뜀.
export type SelectOption = { value: string; label: string; disabled?: boolean };

type Props = {
  value: string;
  onChange: (value: string) => void;
  /** [값, 이름] 목록 또는 { value, label, disabled } */
  options: readonly (readonly [string, string])[] | readonly SelectOption[];
  /** 맨 위 빈 값 줄 이름 ("전체" 등). 주면 "" 값 줄이 생김 */
  empty?: string;
  /** 고른 값이 목록에 없을 때 상자에 보일 글자 */
  placeholder?: string;
  /** 바깥 라벨 요소 id (SelectField 등). 없으면 ariaLabel */
  labelledBy?: string;
  ariaLabel?: string;
  size?: "normal" | "small";
  disabled?: boolean;
  className?: string;
  id?: string;
};

const LIST_MAX = 300;

export function Select({ value, onChange, options, empty, placeholder = "고르세요", labelledBy, ariaLabel, size = "normal", disabled, className, id: idProp }: Props) {
  const opts: SelectOption[] = [
    ...(empty !== undefined ? [{ value: "", label: empty }] : []),
    ...options.map((o) => (Array.isArray(o) ? { value: (o as readonly [string, string])[0], label: (o as readonly [string, string])[1] } : (o as SelectOption))),
  ];
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const [pos, setPos] = useState<{ top?: number; bottom?: number; left: number; width: number; up: boolean } | null>(null);
  const boxRef = useRef<HTMLDivElement>(null);
  const listRef = useRef<HTMLUListElement>(null);
  const auto = useId();
  const id = idProp ?? auto;
  const current = opts.find((o) => o.value === value);
  const enabled = opts.map((o, i) => (o.disabled ? -1 : i)).filter((i) => i >= 0);

  const follow = useEffectEvent(() => place());
  useEffect(() => {
    if (!open) return;
    const close = (e: PointerEvent) => {
      if (!boxRef.current?.contains(e.target as Node)) setOpen(false);
    };
    // 쪽·창 본문이 굴러도 목록은 상자를 따라감 (창 안 내용이 늦게 늘어 본문이 굴러도 닫히지 않게), 상자가 화면 밖으로 나가면 닫음
    const shut = (e: Event) => {
      if (listRef.current && e.target instanceof Node && listRef.current.contains(e.target)) return;
      follow();
    };
    const resize = () => setOpen(false);
    document.addEventListener("pointerdown", close);
    window.addEventListener("scroll", shut, true);
    window.addEventListener("resize", resize);
    return () => {
      document.removeEventListener("pointerdown", close);
      window.removeEventListener("scroll", shut, true);
      window.removeEventListener("resize", resize);
    };
  }, [open]);

  // 가리키는 줄이 목록 안에 보이게 (scrollIntoView는 창·쪽까지 굴려 목록이 닫히므로 목록만 굴림)
  useLayoutEffect(() => {
    const list = listRef.current;
    const item = document.getElementById(`${id}-opt-${active}`);
    if (!open || !list || !item) return;
    if (item.offsetTop < list.scrollTop) list.scrollTop = item.offsetTop;
    else if (item.offsetTop + item.offsetHeight > list.scrollTop + list.clientHeight) list.scrollTop = item.offsetTop + item.offsetHeight - list.clientHeight;
  }, [open, active, id]);

  // 목록 자리: 상자 아래에 붙이고 아래가 모자라면 위로
  function place() {
    if (!boxRef.current) return;
    const r = boxRef.current.getBoundingClientRect();
    if (r.bottom < 0 || r.top > window.innerHeight) {
      setOpen(false);
      return;
    }
    const need = Math.min(LIST_MAX, opts.length * 30 + 12);
    const up = window.innerHeight - r.bottom < need && r.top > window.innerHeight - r.bottom;
    // 상자 테두리 한 줄 위에 겹쳐(쇼핑몰과 같음) 상자와 목록이 한 사각형으로 보이게
    const edge = boxRef.current.clientTop;
    setPos(up ? { bottom: window.innerHeight - r.top - edge, left: r.left, width: r.width, up } : { top: r.bottom - edge, left: r.left, width: r.width, up });
  }

  function openList() {
    if (disabled || enabled.length === 0) return;
    const sel = opts.findIndex((o) => o.value === value && !o.disabled);
    setActive(sel >= 0 ? sel : enabled[0]);
    place();
    setOpen(true);
  }

  function choose(i: number) {
    if (opts[i]?.disabled) return;
    setOpen(false);
    if (opts[i].value !== value) onChange(opts[i].value);
  }

  function step(dir: 1 | -1) {
    const p = enabled.indexOf(active);
    const next = enabled[Math.min(Math.max(p + dir, 0), enabled.length - 1)];
    if (next != null) setActive(next);
  }

  function onKeyDown(e: KeyboardEvent<HTMLButtonElement>) {
    switch (e.key) {
      case "ArrowDown":
        e.preventDefault();
        if (!open) openList();
        else step(1);
        return;
      case "ArrowUp":
        e.preventDefault();
        if (!open) openList();
        else step(-1);
        return;
      case "Home":
        if (open) { e.preventDefault(); setActive(enabled[0]); }
        return;
      case "End":
        if (open) { e.preventDefault(); setActive(enabled[enabled.length - 1]); }
        return;
      case "Enter":
      case " ":
        e.preventDefault();
        if (open) choose(active);
        else openList();
        return;
      case "Escape":
        if (open) { e.preventDefault(); setOpen(false); }
        return;
      case "Tab":
        setOpen(false);
        return;
    }
    // 글자: 그 글자로 시작하는 다음 줄
    if (e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) {
      const k = e.key.toLowerCase();
      const start = enabled.indexOf(active);
      const order = [...enabled.slice(start + 1), ...enabled.slice(0, start + 1)];
      const hit = order.find((i) => opts[i].label.toLowerCase().startsWith(k));
      if (hit != null) {
        if (!open) openList();
        setActive(hit);
      }
    }
  }

  const cls = [styles.box, open ? styles.open : "", pos?.up ? styles.up : "", size === "small" ? styles.small : "", disabled ? styles.disabled : "", className ?? ""].join(" ");
  return (
    <div ref={boxRef} className={cls}>
      <button
        type="button"
        role="combobox"
        id={id}
        className={styles.button}
        disabled={disabled}
        aria-labelledby={labelledBy}
        aria-label={labelledBy ? undefined : ariaLabel}
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={`${id}-list`}
        aria-activedescendant={open ? `${id}-opt-${active}` : undefined}
        onClick={() => (open ? setOpen(false) : openList())}
        onKeyDown={onKeyDown}
      >
        <span id={`${id}-value`} className={current ? styles.value : styles.placeholder}>
          {current?.label ?? placeholder}
        </span>
      </button>
      <ul ref={listRef} id={`${id}-list`} role="listbox" aria-labelledby={labelledBy} aria-label={labelledBy ? undefined : ariaLabel}
        className={styles.list} hidden={!open}
        style={pos ? { top: pos.top, bottom: pos.bottom, left: pos.left, width: pos.width } : undefined}>
        {opts.map((o, i) => (
          <li
            key={`${o.value}-${i}`}
            id={`${id}-opt-${i}`}
            role="option"
            data-value={o.value}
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
