"use client";

import { useId, useState, type InputHTMLAttributes } from "react";
import styles from "./Field.module.css";

// 공용 입력 칸 (프론트엔드 공통 규칙). 시안 .popup-input + .popup-label: 라벨이 칸 안에 있다가 값이 있거나 초점이면 위로 올라간다(placeholder=" "로 판단).
// 비밀번호는 오른쪽 눈 아이콘으로 보이기·숨기기 (시안 .toggleBtn).
type Props = Omit<InputHTMLAttributes<HTMLInputElement>, "placeholder"> & {
  label: string;
  hint?: string;
  error?: string;
};

export function Field({ label, hint, error, type = "text", ...rest }: Props) {
  const id = useId();
  const [shown, setShown] = useState(false);
  const password = type === "password";
  const describedBy = error ? `${id}-err` : hint ? `${id}-hint` : undefined;
  return (
    <div className={styles.wrap}>
      <span className={`${styles.field} ${password ? styles.password : ""}`}>
        <input
          id={id}
          type={password && shown ? "text" : type}
          placeholder=" "
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          {...rest}
        />
        <label htmlFor={id}>{label}</label>
        {password && (
          <button
            type="button"
            className={styles.toggle}
            aria-pressed={shown}
            aria-label={shown ? "Hide password" : "Show password"}
            onClick={() => setShown(!shown)}
          />
        )}
      </span>
      {error ? (
        <p id={`${id}-err`} className={styles.error}>
          {error}
        </p>
      ) : hint ? (
        <p id={`${id}-hint`} className={styles.hint}>
          {hint}
        </p>
      ) : null}
    </div>
  );
}
