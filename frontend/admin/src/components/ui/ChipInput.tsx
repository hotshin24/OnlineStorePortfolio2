import { useState } from "react";
import form from "./Form.module.css";
import styles from "./ChipInput.module.css";

// 칩 목록 입력 (새 공용, 관리자 10): 검색 별칭·측정 부위·필수 상세 속성 키. Enter 또는 [더하기]로 넣고 칩의 ×로 뺀다. 같은 값은 한 번만.
export function ChipInput({ label, value, onChange, max, maxLength, upper }: {
  label: string; value: string[]; onChange: (v: string[]) => void; max?: number; maxLength?: number; upper?: boolean;
}) {
  const [draft, setDraft] = useState("");
  const add = () => {
    const v = (upper ? draft.toUpperCase() : draft).trim();
    if (!v || value.includes(v) || (max !== undefined && value.length >= max)) return;
    onChange([...value, v]);
    setDraft("");
  };
  return (
    <div className={form.field}>
      <span>
        {label}
        {max !== undefined && ` (${value.length}/${max})`}
      </span>
      <ul className={styles.chips} aria-label={label}>
        {value.map((v) => (
          <li key={v} className={styles.chip}>
            {v}
            <button type="button" className={styles.remove} onClick={() => onChange(value.filter((x) => x !== v))} aria-label={`${v} 빼기`}>
              ×
            </button>
          </li>
        ))}
      </ul>
      <div className={styles.addRow}>
        <input
          className={form.control}
          value={draft}
          maxLength={maxLength}
          aria-label={`${label} 새 값`}
          onChange={(e) => setDraft(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Enter") {
              e.preventDefault();
              add();
            }
          }}
        />
        <button type="button" className={styles.addButton} onClick={add} disabled={max !== undefined && value.length >= max}>
          더하기
        </button>
      </div>
    </div>
  );
}
