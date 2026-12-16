import { useEffect, useRef, type ReactNode } from "react";
import styles from "./Dialog.module.css";

// 창 (새 공용, 관리자 02): <dialog> 모달. 제목·본문·단추 줄. Esc·닫기는 onClose. 처리 창(보류·배송지·반품 확인 등)이 함께 쓴다.
export function Dialog({ title, open, onClose, children, actions, wide }: {
  title: string;
  open: boolean;
  onClose: () => void;
  children: ReactNode;
  actions?: ReactNode;
  wide?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) {
      d.showModal();
      // 초점은 "닫기"가 아니라 본문의 첫 입력 칸으로
      d.querySelector<HTMLElement>(`.${styles.body} input:not([readonly]), .${styles.body} select, .${styles.body} textarea, .${styles.body} button`)?.focus();
    }
    if (!open && d.open) d.close();
  }, [open]);
  if (!open) return null;
  return (
    <dialog ref={ref} className={`${styles.dialog} ${wide ? styles.wide : ""}`} aria-labelledby="dialog-title" onClose={onClose}>
      <div className={styles.head}>
        <h2 id="dialog-title">{title}</h2>
        <button type="button" className={styles.close} onClick={onClose} aria-label="닫기">
          닫기
        </button>
      </div>
      <div className={styles.body}>{children}</div>
      {actions && <div className={styles.actions}>{actions}</div>}
    </dialog>
  );
}
