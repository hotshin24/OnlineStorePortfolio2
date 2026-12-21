"use client";

import { useEffect, useId, useRef, useState, type ChangeEvent, type InputHTMLAttributes } from "react";
import styles from "./Field.module.css";

// 공용 입력 칸 (프론트엔드 공통 규칙). 시안 .popup-input + .popup-label: 라벨이 칸 안에 있다가 값이 있거나 초점이면 위로 올라간다(placeholder=" "로 판단).
// 비밀번호는 오른쪽 눈 아이콘으로 보이기·숨기기 (시안 .toggleBtn).
// 하이드레이션 전에 친 값: React가 칸에 붙기 전에 들어온 글자는 화면에만 남고 상태에는 없어, 보내면 "비었음"으로 처리되고
// 그 오류로 다시 그리며 칸까지 비워진다(느린 모바일, 화면 시험 track.spec 흔들림의 원인). 붙은 직후 한 번 화면 값을 상태로 올린다.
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
  const ref = useRef<HTMLInputElement>(null);
  const { value, onChange } = rest;
  useEffect(() => {
    const el = ref.current;
    // 값을 쥐는 칸(value가 있음)에서 화면 값이 상태와 다를 때만. 처음 한 번만 본다.
    if (el && onChange && value !== undefined && el.value !== String(value)) onChange({ target: el, currentTarget: el } as ChangeEvent<HTMLInputElement>);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  return (
    <div className={styles.wrap}>
      <span className={`${styles.field} ${password ? styles.password : ""}`}>
        <input
          ref={ref}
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
