"use client";

import { useEffect, useRef, type ReactNode } from "react";
import styles from "./DemoDialog.module.css";

// 공용 확인 팝업 (프론트엔드 공통 규칙, 고객 08 새 공용): 주문 취소·구매 확정·결제 수단 고르기가 함께 쓴다.
// 모양은 데모 업체 창과 같은 DemoDialog.module.css (베이지 바탕·1px 선·50px 버튼). Esc·Cancel은 onClose.
type Props = {
  open: boolean;
  title: string;
  children?: ReactNode;
  confirmLabel: string;
  cancelLabel?: string;
  busy?: boolean;
  error?: string | null;
  confirmDisabled?: boolean;
  onConfirm: () => void;
  onClose: () => void;
};

export function ConfirmDialog({ open, title, children, confirmLabel, cancelLabel = "Cancel", busy, error, confirmDisabled, onConfirm, onClose }: Props) {
  const ref = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);

  return (
    <dialog ref={ref} className={styles.dialog} aria-labelledby="confirm-title" onCancel={(e) => (e.preventDefault(), busy || onClose())}>
      {open && (
        <>
          <div className={styles.head}>
            <h2 id="confirm-title">{title}</h2>
          </div>
          <div className={styles.text}>{children}</div>
          {error && (
            <p className={styles.error} role="alert">
              {error}
            </p>
          )}
          <div className={styles.buttons}>
            <button type="button" className={styles.primary} onClick={onConfirm} disabled={busy || confirmDisabled}>
              {busy ? "Please wait…" : confirmLabel}
            </button>
            <button type="button" className={styles.secondary} onClick={onClose} disabled={busy}>
              {cancelLabel}
            </button>
          </div>
        </>
      )}
    </dialog>
  );
}
