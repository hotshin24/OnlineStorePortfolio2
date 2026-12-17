import type { ReactNode } from "react";
import form from "./Form.module.css";
import styles from "./Page.module.css";

// 처리 창 안의 작은 부품 (공용, 관리자 02 주문 처리 창에서 빼서 관리자 03 결제 처리 창과 함께 씀)

type Codes = readonly (readonly [string, string])[];

export function SelectField({ label, value, onChange, list, empty, disabled }: {
  label: string; value: string; onChange: (v: string) => void; list: Codes; empty?: string; disabled?: boolean;
}) {
  return (
    <label className={form.field}>
      <span>{label}</span>
      <select className={form.control} value={value} onChange={(e) => onChange(e.target.value)} disabled={disabled}>
        {empty !== undefined && <option value="">{empty}</option>}
        {list.map(([c, n]) => (
          <option key={c} value={c}>
            {n}
          </option>
        ))}
      </select>
    </label>
  );
}

export function MemoField({ value, onChange, label = "메모", maxLength = 200 }: { value: string; onChange: (v: string) => void; label?: string; maxLength?: number }) {
  return (
    <label className={form.field}>
      <span>{label}</span>
      <textarea className={form.control} rows={3} maxLength={maxLength} value={value} onChange={(e) => onChange(e.target.value)} />
    </label>
  );
}

/** 창 아래 단추 줄: [취소] [처리]. 처리 단추는 formId의 form을 보냄 */
export function DialogActions({ busy, ok, okText, onCancel, formId }: { busy: boolean; ok: boolean; okText: string; onCancel: () => void; formId: string }): ReactNode {
  return (
    <>
      <button type="button" className={styles.cancel} onClick={onCancel}>
        취소
      </button>
      <button type="submit" form={formId} className={styles.ok} disabled={busy || !ok}>
        {busy ? "처리 중…" : okText}
      </button>
    </>
  );
}
