"use client";

import { useId, type ReactNode } from "react";
import form from "./Form.module.css";
import styles from "./PhotoPicker.module.css";

// 새 공용 (21번, 6번 검토): 사진 고르기와 미리 보기. 형식·크기 검사와 줄이기는 쓰는 쪽이 한다.
// removed: 저장된 사진을 빼기로 한 것(저장 전에는 Undo). children: 사진마다 붙일 내용(활용 동의 등).
export type PickedPhoto = { key: string; url: string | null; removed?: boolean; error?: string };

type Props = {
  legend: string;
  photos: PickedPhoto[];
  max: number;
  accept: string;
  busy?: boolean;
  error?: string | null;
  hint?: ReactNode;
  onAdd: (files: File[]) => void;
  onRemove: (key: string) => void;
  onUndo?: (key: string) => void;
  children?: (photo: PickedPhoto) => ReactNode;
};

export function PhotoPicker({ legend, photos, max, accept, busy, error, hint, onAdd, onRemove, onUndo, children }: Props) {
  const id = useId();
  const full = photos.filter((p) => !p.removed).length >= max;
  // 누른 단추가 사라져도 초점이 쪽 맨 위로 튀지 않게: 같은 줄에 생기는 단추(Remove ↔ Undo), 줄이 없어졌으면 Add photos로
  const act = (key: string, work?: (key: string) => void) => {
    work?.(key);
    requestAnimationFrame(() => (document.getElementById(`${id}-${key}`) ?? document.getElementById(id))?.focus());
  };
  return (
    <fieldset className={form.fieldset}>
      <legend className={form.legend}>{legend}</legend>
      {photos.length > 0 && (
        <ul className={styles.list}>
          {photos.map((p, i) => (
            <li key={p.key} className={styles.item}>
              <div className={`${styles.thumb} ${p.removed ? styles.removed : ""}`}>
                {/* eslint-disable-next-line @next/next/no-img-element -- 브라우저 안의 blob: 주소라 next/image가 줄일 수 없음 */}
                {p.url && <img src={p.url} alt={`Selected photo ${i + 1}`} />}
              </div>
              <div className={styles.side}>
                {p.removed ? (
                  <p className={styles.note}>
                    Will be removed{" "}
                    <button id={`${id}-${p.key}`} type="button" className={form.textLink} disabled={full} aria-describedby={full ? `${id}-full-${p.key}` : undefined} onClick={() => act(p.key, onUndo)}>
                      Undo<span className={styles.srOnly}> removing photo {i + 1}</span>
                    </button>
                    {full && <span id={`${id}-full-${p.key}`}> Remove another photo first to undo.</span>}
                  </p>
                ) : (
                  <>
                    <button id={`${id}-${p.key}`} type="button" className={form.textLink} onClick={() => act(p.key, onRemove)}>
                      Remove<span className={styles.srOnly}> photo {i + 1}</span>
                    </button>
                    {children?.(p)}
                  </>
                )}
                {p.error && (
                  <p className={styles.error} role="alert">
                    {p.error}
                  </p>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
      <div className={`${styles.add} ${full || busy ? styles.off : ""}`}>
        <input
          id={id}
          type="file"
          accept={accept}
          multiple
          disabled={full || busy}
          aria-describedby={error ? `${id}-err` : undefined}
          onChange={(e) => {
            const files = [...(e.target.files ?? [])];
            e.target.value = ""; // 뺀 사진을 다시 고를 수 있게
            if (files.length) onAdd(files);
          }}
        />
        <label htmlFor={id} className={styles.addButton}>{busy ? "Preparing photos…" : "Add photos"}</label>
      </div>
      {error && (
        <p id={`${id}-err`} className={styles.error} role="alert">
          {error}
        </p>
      )}
      {hint && <div className={styles.note}>{hint}</div>}
    </fieldset>
  );
}
