import type { FormEvent, ReactNode } from "react";
import { errorText } from "../../lib/errors";
import { Dialog } from "./Dialog";
import { DialogActions } from "./DialogParts";
import form from "./Form.module.css";
import styles from "./Page.module.css";

// 처리 창 틀 (새 공용, 22번): 창 + 오류 문구 + 폼 + [취소][처리]. Enter로도 보내고, 막혀 있거나 처리 중이면 보내지 않는다.
export function FormDialog({ id, title, okText, ok, busy, error, onClose, onSubmit, wide, children }: {
  id: string; title: string; okText: string; ok: boolean; busy: boolean; error: unknown; onClose: () => void; onSubmit: () => void; wide?: boolean; children: ReactNode;
}) {
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (ok && !busy) onSubmit();
  };
  return (
    <Dialog title={title} open onClose={onClose} wide={wide} actions={<DialogActions busy={busy} ok={ok} okText={okText} onCancel={onClose} formId={id} />}>
      <form id={id} className={styles.dialogForm} onSubmit={submit}>
        {error ? <p className={form.alert} role="alert">{errorText(error)}</p> : null}
        {children}
      </form>
    </Dialog>
  );
}
