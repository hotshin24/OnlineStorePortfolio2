import { useId, type ReactNode } from "react";
import { nowLocal } from "../../lib/format";
import { Select } from "./Select";
import form from "./Form.module.css";
import styles from "./Page.module.css";

// 처리 창 안의 작은 부품 (공용, 관리자 02 주문 처리 창에서 빼서 관리자 03 결제 처리 창과 함께 씀)

type Codes = readonly (readonly [string, string])[];

export function SelectField({ label, value, onChange, list, empty, disabled }: {
  label: string; value: string; onChange: (v: string) => void; list: Codes; empty?: string; disabled?: boolean;
}) {
  const id = useId();
  // 쇼핑몰과 같은 드롭다운 (관리자 31 IM-948 B). 라벨은 <label> 대신 span id로 이어 줌 (콤보박스가 단추라서)
  return (
    <div className={form.field}>
      <span id={`${id}-label`}>{label}</span>
      <Select value={value} onChange={onChange} options={list} empty={empty} disabled={disabled} labelledBy={`${id}-label`} />
    </div>
  );
}

export function MemoField({ value, onChange, label = "메모", maxLength = 200, disabled }: { value: string; onChange: (v: string) => void; label?: string; maxLength?: number; disabled?: boolean }) {
  const id = useId();
  const full = value.length >= maxLength;   // 상한에 닿으면 더 적은 글이 조용히 잘리므로 알린다 (STB-46). 라벨 밖에 두어 칸 이름은 그대로
  return (
    <>
      <label className={form.field}>
        <span>{label}</span>
        <textarea className={form.control} rows={3} maxLength={maxLength} disabled={disabled} value={value} onChange={(e) => onChange(e.target.value)} aria-describedby={full ? id : undefined} />
      </label>
      {full && <p id={id} role="status" className={form.small}>최대 {maxLength.toLocaleString("ko-KR")}자까지 적을 수 있습니다. 넘는 글은 들어가지 않습니다.</p>}
    </>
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

/** 일시 칸 (4차 입고 처리 창에서 옮김). 지금보다 뒤는 고를 수 없다. 앞뒤 순서를 초까지 따지는 일시는 seconds */
export const DateTimeField = ({ label, value, onChange, seconds }: { label: string; value: string; onChange: (v: string) => void; seconds?: boolean }) => (
  <label className={form.field}>
    <span>{label}</span>
    <input type="datetime-local" className={form.control} step={seconds ? 1 : undefined} max={nowLocal(seconds ? 19 : 16)} value={value} onChange={(e) => onChange(e.target.value)} />
  </label>
);

/** PDF 고르기 (4차 입고 처리 창에서 옮김) */
export const PdfField = ({ label, onChange }: { label: string; onChange: (f: File | null) => void }) => (
  <label className={form.field}>
    <span>{label}</span>
    <input type="file" className={form.control} accept=".pdf,application/pdf" onChange={(e) => onChange(e.target.files?.[0] ?? null)} />
  </label>
);
