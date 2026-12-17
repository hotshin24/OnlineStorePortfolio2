import { useState, type ReactNode } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { ChipInput } from "../../components/ui/ChipInput";
import { ColorSwatch } from "../../components/ui/ColorSwatch";
import { errorText } from "../../lib/errors";
import { actRow, createRow, updateRow, useMasterRefresh, type Kind, type MRow } from "../../lib/productMasters";
import type { CodeList } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 10 처리 창 (IM-642 A: 구역마다 [편집] 창 하나가 바꾼 칸만 PUT). 화면의 막음은 미리 알려 주는 것이고 최종 판단은 서버.
// 성공·실패 모두 목록·상세를 다시 읽는다 (409 MASTER_CHANGED면 최신을 보여 줌).
const FORM = "master-dialog-form";

export type Spec = {
  key: string;
  label: string;
  type: "text" | "area" | "date" | "datetime" | "int" | "dec" | "select" | "admin" | "yn" | "chips" | "hex";
  list?: CodeList;
  max?: number;
  maxLength?: number;
  upper?: boolean;
  disabled?: boolean;
  required?: boolean;
  hint?: string;
};

type V = string | string[] | boolean;

function initial(s: Spec, row: MRow): V {
  const v = row[s.key];
  if (s.type === "chips") return Array.isArray(v) ? v.map(String) : [];
  if (s.type === "yn") return v === "Y";
  if (v === null || v === undefined) return "";
  if (s.type === "datetime") return String(v).slice(0, 16);
  return String(v);
}

function out(s: Spec, v: V): unknown {
  if (s.type === "chips") return v;
  if (s.type === "yn") return v ? "Y" : "N";
  const t = (v as string).trim();
  if (t === "") return null;
  if (s.type === "int" || s.type === "dec" || s.type === "admin") return Number(t);
  if (s.type === "datetime") return `${t}:00`;
  return t;
}

function same(a: V, b: V): boolean {
  return JSON.stringify(a) === JSON.stringify(b);
}

function Input({ s, value, set }: { s: Spec; value: V; set: (v: V) => void }) {
  const str = value as string;
  if (s.type === "chips") return <ChipInput label={s.label} value={value as string[]} onChange={set} max={s.max} maxLength={s.maxLength} upper={s.upper} />;
  if (s.type === "yn")
    return (
      <label className={form.check}>
        <input type="checkbox" checked={value as boolean} onChange={(e) => set(e.target.checked)} disabled={s.disabled} />
        {s.label}
      </label>
    );
  if (s.type === "select" || s.type === "admin")
    return <SelectField label={s.label} value={str} onChange={set} list={s.list ?? []} empty="(없음)" disabled={s.disabled} />;
  if (s.type === "area") return <MemoField label={s.label} value={str} onChange={set} maxLength={s.maxLength ?? 1000} />;
  const type = { date: "date", datetime: "datetime-local" }[s.type as string] ?? "text";
  return (
    <label className={form.field}>
      <span>
        {s.label}
        {s.type === "hex" && <ColorSwatch hex={str} />}
      </span>
      <input
        className={form.control}
        type={type}
        value={str}
        maxLength={s.maxLength}
        disabled={s.disabled}
        required={s.required}
        inputMode={s.type === "int" || s.type === "dec" ? "decimal" : undefined}
        placeholder={s.type === "hex" ? "#6D1F2B" : undefined}
        onChange={(e) => set(s.upper ? e.target.value.toUpperCase() : e.target.value)}
      />
    </label>
  );
}

/** 칸 묶음 편집 창: create면 POST(채운 칸 모두), 아니면 PUT(바뀐 칸만) */
export function EditDialog({ kind, title, row, specs, create, note, onClose, onDone, extra }: {
  kind: Kind; title: string; row: MRow; specs: Spec[]; create?: boolean; note?: ReactNode;
  onClose: () => void; onDone: (text: string, saved?: MRow) => void; extra?: MRow;
}) {
  const refresh = useMasterRefresh();
  const [vals, setVals] = useState<Record<string, V>>(() => Object.fromEntries(specs.map((s) => [s.key, initial(s, row)])));
  const start = Object.fromEntries(specs.map((s) => [s.key, initial(s, row)]));
  const changed = specs.filter((s) => !same(vals[s.key], start[s.key]));
  const missing = specs.filter((s) => s.required && out(s, vals[s.key]) === null);
  const m = useMutation({
    mutationFn: () => {
      const body: MRow = { ...extra };
      for (const s of create ? specs : changed) {
        const v = out(s, vals[s.key]);
        if (!create || v !== null) body[s.key] = v;
      }
      return create ? createRow(kind, body) : updateRow(kind, row, body);
    },
    onSettled: refresh,
    onSuccess: (saved) => onDone(create ? "만들었습니다. 사용 시작 전 상태입니다." : `${changed.length}칸을 저장했습니다.`, saved),
  });
  return (
    <Dialog title={title} open onClose={onClose} wide={specs.length > 6}
      actions={<DialogActions busy={m.isPending} ok={(create || changed.length > 0) && missing.length === 0} okText={create ? "만들기" : "저장"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {note && <p className={form.small}>{note}</p>}
        {specs.map((s) => (
          <div key={s.key}>
            <Input s={s} value={vals[s.key]} set={(v) => setVals((x) => ({ ...x, [s.key]: v }))} />
            {s.hint && <p className={form.small}>{s.hint}</p>}
          </div>
        ))}
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 사용 중지 창: 사유(기타면 상세 필수) + 후속 행 (needSuccessor 사유면 필수, allowSuccessor 사유에서만 보임) */
export function StopDialog({ kind, row, title, reasons, successorKey, successors, allowSuccessor, needSuccessor, note, onClose, onDone }: {
  kind: Kind; row: MRow; title: string; reasons: CodeList; successorKey: string; successors: CodeList;
  allowSuccessor: string[]; needSuccessor: string[]; note?: ReactNode; onClose: () => void; onDone: (text: string) => void;
}) {
  const refresh = useMasterRefresh();
  const [reason, setReason] = useState("");
  const [cn, setCn] = useState("");
  const [succ, setSucc] = useState("");
  const showSucc = allowSuccessor.includes(reason);
  const ok = !!reason && (reason !== "OTHER" || cn.trim() !== "") && (!needSuccessor.includes(reason) || succ !== "");
  const m = useMutation({
    mutationFn: () => actRow(kind, row, "stop", { stopReasonCd: reason, stopReasonCn: cn.trim() || null, [successorKey]: showSucc && succ ? Number(succ) : null }),
    onSettled: refresh,
    onSuccess: () => onDone("사용 중지했습니다."),
  });
  return (
    <Dialog title={title} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText="사용 중지" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {note && <p className={form.small}>{note}</p>}
        <SelectField label="중지 사유" value={reason} onChange={setReason} list={reasons} empty="고르세요" />
        {showSucc && <SelectField label={needSuccessor.includes(reason) ? "후속 (필수)" : "후속 (선택)"} value={succ} onChange={setSucc} list={successors} empty="(없음)" />}
        <MemoField label={reason === "OTHER" ? "상세 사유 (필수)" : "상세 사유"} value={cn} onChange={setCn} maxLength={333} />
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 확인만 받는 처리 (재개·승인·반려·운영 계획 확정) */
export function ConfirmDialog({ kind, row, action, title, okText, children, done, onClose, onDone }: {
  kind: Kind; row: MRow; action: string; title: string; okText: string; children: ReactNode; done: string; onClose: () => void; onDone: (text: string) => void;
}) {
  const refresh = useMasterRefresh();
  const m = useMutation({ mutationFn: () => actRow(kind, row, action), onSettled: refresh, onSuccess: () => onDone(done) });
  return (
    <Dialog title={title} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok okText={okText} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {children}
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 시즌 상태 전이 (PC-240 A, PC-241 A): 마감·취소면 사유 필수, 조기 마감·기타면 상세 필수 */
export function TransitDialog({ row, to, toName, reasons, onClose, onDone }: {
  row: MRow; to: string; toName: string; reasons: CodeList; onClose: () => void; onDone: (text: string) => void;
}) {
  const refresh = useMasterRefresh();
  const [reason, setReason] = useState("");
  const [cn, setCn] = useState("");
  const ending = reasons.length > 0;
  const ok = !ending || (!!reason && (!["EARLY_CLOSE", "OTHER"].includes(reason) || cn.trim() !== ""));
  const m = useMutation({
    mutationFn: () => actRow("seasons", row, "status", { toStatusCd: to, endReasonCd: reason || null, endReasonCn: cn.trim() || null }),
    onSettled: refresh,
    onSuccess: () => onDone(`${toName}(으)로 바꿨습니다.`),
  });
  return (
    <Dialog title={`시즌 ${String(row.seasonCd)} → ${toName}`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={ok} okText={toName} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>상태는 앞으로만 바뀌고 전이마다 상태 이력이 남습니다 (PC-240 A).</p>
        {ending && (
          <>
            <p className={form.small}>운영 마감·기획 취소가 되면 사용 N이 되어 새 품번을 발급하지 않습니다.</p>
            <SelectField label="사유" value={reason} onChange={setReason} list={reasons} empty="고르세요" />
            <MemoField label={["EARLY_CLOSE", "OTHER"].includes(reason) ? "상세 사유 (필수)" : "상세 사유"} value={cn} onChange={setCn} maxLength={333} />
          </>
        )}
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 관리 분류 기준 검토 완료 (PC-218 A): 다음 검토 예정일은 오늘 뒤 */
export function ReviewDialog({ row, onClose, onDone }: { row: MRow; onClose: () => void; onDone: (text: string) => void }) {
  const refresh = useMasterRefresh();
  const [due, setDue] = useState(typeof row.nextReviewDueDt === "string" ? row.nextReviewDueDt : "");
  const m = useMutation({
    mutationFn: () => actRow("categories", row, "review", { nextReviewDueDt: due || null }),
    onSettled: refresh,
    onSuccess: () => onDone("검토 완료를 남겼습니다."),
  });
  return (
    <Dialog title={`검토 완료: ${String(row.categoryNm)}`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok okText="검토 완료" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>내용을 바꾸지 않아도 검토한 일시와 관리자가 남습니다.</p>
        <label className={form.field}>
          <span>다음 검토 예정일 (오늘 뒤)</span>
          <input type="date" className={form.control} value={due} onChange={(e) => setDue(e.target.value)} />
        </label>
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
