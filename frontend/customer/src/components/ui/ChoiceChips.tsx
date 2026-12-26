"use client";

import form from "./Form.module.css";
import styles from "./ChoiceChips.module.css";

// 새 공용 (21번, 6번 검토): 몇 개 가운데 하나를 고르는 칸. 실제 라디오라 키보드가 그대로 동작하고, 모양만 상자다(상세의 사이즈 단추와 같은 테두리).
// onClear를 주면 "Clear" 단추로 고른 것을 되돌린다 (고르지 않아도 되는 항목).
type Props = {
  name: string;
  legend: string;
  options: { value: string; label: string }[];
  value: string | null;
  onChange: (value: string) => void;
  onClear?: () => void;
  error?: string;
};

export function ChoiceChips({ name, legend, options, value, onChange, onClear, error }: Props) {
  return (
    <fieldset className={form.fieldset} aria-describedby={error ? `${name}-err` : undefined}>
      <legend className={form.legend}>{legend}</legend>
      <div className={styles.row}>
        {options.map((o) => (
          <label key={o.value} className={styles.chip}>
            <input type="radio" name={name} value={o.value} checked={value === o.value} onChange={() => onChange(o.value)} />
            <span>{o.label}</span>
          </label>
        ))}
        {onClear && value && (
          <button type="button" className={form.textLink} onClick={(e) => (e.currentTarget.closest("fieldset")?.querySelector("input")?.focus(), onClear())}>
            Clear<span className={styles.srOnly}> {legend}</span>
          </button>
        )}
      </div>
      {error && (
        <p id={`${name}-err`} className={styles.error} role="alert">
          {error}
        </p>
      )}
    </fieldset>
  );
}
