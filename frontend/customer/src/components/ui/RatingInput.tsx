"use client";

import { Star } from "./StarRating";
import form from "./Form.module.css";
import styles from "./RatingInput.module.css";

// 새 공용 (21번, 6번 검토): 별점 고르기. 실제 라디오 5개라 화살표 키와 화면 읽기 프로그램이 그대로 동작한다. 별 하나 44×44px.
type Props = { name: string; legend: string; value: number; onChange: (value: number) => void; error?: string };

export function RatingInput({ name, legend, value, onChange, error }: Props) {
  return (
    <fieldset className={form.fieldset} aria-describedby={error ? `${name}-err` : undefined}>
      <legend className={form.legend}>{legend}</legend>
      <div className={styles.row}>
        {[1, 2, 3, 4, 5].map((n) => (
          <label key={n} className={styles.star}>
            <input type="radio" name={name} value={n} checked={value === n} onChange={() => onChange(n)} />
            <span className={styles.srOnly}>{n === 1 ? "1 star" : `${n} stars`}</span>
            <Star fill={n <= value ? 1 : 0} />
          </label>
        ))}
        {value > 0 && (
          <span className={styles.text} aria-hidden>
            {value} out of 5
          </span>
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
