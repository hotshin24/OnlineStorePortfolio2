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
  // Esc는 브라우저가 창을 먼저 닫는다. 화면이 닫기를 미루면(한 번 더 묻기) 창만 사라지고 다시 열리지 않으므로, 닫을지는 onClose가 정한다 (D23-37).
  // Esc를 잇달아 누르면 cancel을 막아도 닫히는 브라우저가 있어, 닫힌 뒤에도 창이 남아 있어야 하면 다시 연다
  const closed = () => {
    onClose();
    requestAnimationFrame(() => {
      const d = ref.current;
      if (d?.isConnected && !d.open) d.showModal();
    });
  };
  return (
    <dialog ref={ref} className={`${styles.dialog} ${wide ? styles.wide : ""}`} aria-labelledby="dialog-title"
      onCancel={(e) => {
        if (e.target !== e.currentTarget) return;   // 안쪽 파일 고르기를 그만둘 때도 cancel이 올라온다
        e.preventDefault();
        onClose();
      }}
      onClose={(e) => e.target === e.currentTarget && closed()}>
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
