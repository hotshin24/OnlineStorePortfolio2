import { useState, type FormEvent } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { DEFECT_REASON, label, RECEIPT_WORK_STATUS } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { addDefectPhoto, completeInspection, correctInspection, defectPhotoUrl, fetchInspection, saveInspection, useReceiptAction, type CheckedLine, type InspectionDetail, type InspectionLine, type ReceiptLine } from "../../lib/receipts";
import { ActionButtons } from "../purchase-orders/PurchaseOrderDetailPage";
import { CancelWorkDialog } from "./ReceiptDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 검수 (4차, 30번, 태그 트리 관리자화면/06 4-10). 화면의 합계 안내는 쓰는 동안의 도움이고 판정은 서버가 한다.
type Draft = { key: number; planId: number; ym: string; normal: string; defects: Record<string, string> };
const N = /^\d{0,7}$/;
const int = (s: string) => Number(s.trim() || 0);
const defectSum = (d: Record<string, string>) => Object.values(d).reduce((n, x) => n + int(x), 0);
const reasons = (d: Record<string, string>) => Object.fromEntries(Object.entries(d).filter(([, v]) => int(v) > 0).map(([k, v]) => [k, int(v)]));
const thisMonth = () => new Date(Date.now() + 9 * 3_600_000).toISOString().slice(0, 7);
const ymText = (ym?: string | null) => (ym ? `${ym.slice(0, 4)}-${ym.slice(4)}` : "제조연월 모름");
let seq = 0;

function DefectFields({ value, onChange, name }: { value: Record<string, string>; onChange: (v: Record<string, string>) => void; name: string }) {
  return (
    <div role="group" aria-label={`${name} 불량 사유별 수량`} className={styles.filterRow}>
      {DEFECT_REASON.map(([k, t]) => (
        <label key={k} className={form.field}>
          <span>{t}</span>
          <input className={form.control} inputMode="numeric" maxLength={7} value={value[k] ?? ""} onChange={(e) => onChange({ ...value, [k]: e.target.value })} aria-invalid={!N.test((value[k] ?? "").trim()) || undefined} />
        </label>
      ))}
    </div>
  );
}

export function InspectionPage() {
  const { inspectionNo = "" } = useParams();
  const { data: d, error, isLoading, refetch } = useQuery({ queryKey: ["inspection", inspectionNo], queryFn: () => fetchInspection(inspectionNo) });
  const [open, setOpen] = useState<"complete" | "cancel" | "correct" | null>(null);
  const [notice, setNotice] = useState("");
  const [dirty, setDirty] = useState(false);
  if (isLoading) return <Loading />;
  if (!d)
    return (
      <>
        <Link className={styles.back} to="/receipts">입고·검수</Link>
        <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "검수가 없습니다." : errorText(error)}</p>
        <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
      </>
    );
  const editing = "save" in d.actions && d.actions.save === null;
  const done = (t: string) => { setOpen(null); setNotice(t); };
  // 저장하지 않은 글이 있는데 완료하면 앞서 저장한 값으로 끝난다
  const actions = dirty && "complete" in d.actions ? { ...d.actions, complete: d.actions.complete ?? "바꾼 내용을 먼저 저장해 주세요." } : d.actions;
  return (
    <>
      <Link className={styles.back} to={`/receipts/${d.receiptNo}`}>입고 {d.receiptNo}</Link>
      <h1 className={styles.title}>검수 {d.inspectionNo} <span className={table.badge}>{label(RECEIPT_WORK_STATUS, d.workStatusCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {d.canceledAt && <p className={form.notice}>{dateTime(d.canceledAt)}에 취소한 검수입니다. {d.cancelReasonCn}</p>}
      <SectionCard title="검수 정보">
        <InfoList rows={[["방법", "전수 검수"], ["도착 일시", dateTime(d.arrivedAt)], ["시작", dateTime(d.startedAt)], ["완료", dateTime(d.completedAt)], ["담당", d.responsibleAdminNm ?? "-"]]} />
        <div className={styles.gapTop}><ActionButtons actions={actions} list={[["complete", "검수 완료", () => setOpen("complete")], ["cancel", "검수 취소", () => setOpen("cancel")], ["correct", "검수 정정", () => setOpen("correct")]]} /></div>
      </SectionCard>
      {editing && <SectionCard title="결과 적기"><ResultForm key={d.rowVer} d={d} onDirty={() => setDirty(true)} onDone={(t) => { setDirty(false); setNotice(t); }} /></SectionCard>}
      <SectionCard title={editing ? "저장한 결과와 불량 사진" : "검수 결과"}>
        {d.lines.length === 0 ? <p>저장한 결과가 없습니다.</p> : d.lines.map((l) => <LineResult key={l.receiptInspectionLineId} d={d} l={l} writable={"save" in d.actions || "correct" in d.actions} onDone={setNotice} />)}
      </SectionCard>
      {open === "complete" && <CompleteDialog d={d} onClose={() => setOpen(null)} onDone={done} />}
      {open === "cancel" && <CancelWorkDialog inspection={d} onClose={() => setOpen(null)} onDone={done} />}
      {open === "correct" && <CorrectDialog d={d} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}

function ResultForm({ d, onDirty, onDone }: { d: InspectionDetail; onDirty: () => void; onDone: (t: string) => void }) {
  const [rows, setRows] = useState<Draft[]>(() => {
    const saved = d.lines.map((l) => ({ key: ++seq, planId: l.inboundPlanId, ym: l.manufacturedYm ? ymText(l.manufacturedYm) : "", normal: String(l.normalQty), defects: Object.fromEntries(Object.entries(l.defectReason ?? {}).map(([k, v]) => [k, String(v)])) }));
    const rest = d.targets.filter((t) => (t.uninspectedQty ?? 0) > 0 && !saved.some((s) => s.planId === t.inboundPlanId)).map((t) => ({ key: ++seq, planId: t.inboundPlanId!, ym: "", normal: "", defects: {} }));
    return [...saved, ...rest];
  });
  const change = (f: (l: Draft[]) => Draft[]) => { onDirty(); setRows(f); };
  const set = (key: number, x: Partial<Draft>) => change((l) => l.map((r) => (r.key === key ? { ...r, ...x } : r)));
  const save = useReceiptAction((lines: CheckedLine[]) => saveInspection(d.inspectionNo, { rowVer: d.rowVer, lines }), () => onDone("검수 결과를 저장했습니다. 아직 재고는 바뀌지 않았습니다."));
  const used = rows.filter((r) => int(r.normal) + defectSum(r.defects) > 0);
  const over = (t: ReceiptLine) => used.filter((r) => r.planId === t.inboundPlanId).reduce((n, r) => n + int(r.normal) + defectSum(r.defects), 0) - (t.uninspectedQty ?? 0);
  const twice = (t: ReceiptLine) => { const m = used.filter((r) => r.planId === t.inboundPlanId).map((r) => r.ym); return new Set(m).size !== m.length; };
  const valid = rows.every((r) => N.test(r.normal.trim()) && Object.values(r.defects).every((x) => N.test(x.trim())));
  const ok = valid && used.length > 0 && !d.targets.some((t) => over(t) > 0 || twice(t));
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (ok && !save.isPending) save.mutate(used.map((r) => ({ inboundPlanId: r.planId, manufacturedYm: r.ym ? r.ym.replace("-", "") : null, normalQty: int(r.normal), defectiveQty: defectSum(r.defects), defectReasons: reasons(r.defects) })));
  };
  return (
    <form onSubmit={submit} aria-label="검수 결과">
      <p className={form.small}>정상 수량은 검수를 완료하면 바로 팔 수 있는 재고가 됩니다. 판단이 어려운 물건은 적지 않고 남겨 두면 다음 검수에서 볼 수 있습니다.</p>
      {d.targets.map((t) => {
        const mine = rows.filter((r) => r.planId === t.inboundPlanId), name = `${t.colorNm} ${t.sizeCd}`, more = over(t);
        if (mine.length === 0) return null;
        return (
          <fieldset key={t.receiptLineId} className={form.fieldset}>
            <legend className={form.legend}>{t.styleNm} {t.colorNm} / {t.sizeCd} ({t.skuNo}), 검수할 수량 {num(t.uninspectedQty)}</legend>
            {mine.map((r, i) => (
              <div key={r.key} role="group" aria-label={`${name} ${i + 1}번째 제조연월`} className={styles.gapTop}>
                <div className={styles.filterRow}>
                  <label className={form.field}><span>제조연월</span><input type="month" className={form.control} max={thisMonth()} value={r.ym} onChange={(e) => set(r.key, { ym: e.target.value })} /></label>
                  <label className={form.field}><span>정상 수량</span><input className={form.control} inputMode="numeric" maxLength={7} value={r.normal} onChange={(e) => set(r.key, { normal: e.target.value })} aria-invalid={!N.test(r.normal.trim()) || undefined} /></label>
                  {mine.length > 1 && <button type="button" className={styles.toolSmall} onClick={() => change((l) => l.filter((x) => x.key !== r.key))}>이 제조연월 빼기</button>}
                </div>
                <p className={form.small}>불량은 사유마다 수량을 적습니다. 불량 합계 {num(defectSum(r.defects))}개</p>
                <DefectFields name={name} value={r.defects} onChange={(v) => set(r.key, { defects: v })} />
              </div>
            ))}
            <button type="button" className={styles.toolSmall} onClick={() => change((l) => [...l, { key: ++seq, planId: t.inboundPlanId!, ym: "", normal: "", defects: {} }])}>다른 제조연월 더하기</button>
            {more > 0 && <p className={form.alert} role="alert">정상과 불량의 합이 검수할 수량보다 {num(more)}개 많습니다.</p>}
            {twice(t) && <p className={form.alert} role="alert">같은 제조연월을 두 번 적었습니다. 한 줄로 합쳐 주세요.</p>}
          </fieldset>
        );
      })}
      {save.error ? <p className={form.alert} role="alert">{errorText(save.error)}</p> : null}
      <button type="submit" className={styles.search} disabled={!ok || save.isPending}>{save.isPending ? "저장 중…" : "결과 저장"}</button>
      <p className={form.small}>불량 사진은 결과를 저장한 뒤 아래에서 올립니다.</p>
    </form>
  );
}

function LineResult({ d, l, writable, onDone }: { d: InspectionDetail; l: InspectionLine; writable: boolean; onDone: (t: string) => void }) {
  const [reason, setReason] = useState("");
  const list = DEFECT_REASON.filter(([k]) => (l.defectReason ?? {})[k]);
  const up = useReceiptAction((f: File) => addDefectPhoto(d.inspectionNo, l.receiptInspectionLineId, reason, f), () => onDone("불량 사진을 올렸습니다."));
  const need = l.defectiveQty > 0 && l.reversedReceiptInspectionLineId == null;
  return (
    <article className={styles.gapTop} aria-label={`${l.skuNo} ${ymText(l.manufacturedYm)}`}>
      <InfoList rows={[
        ["상품", `${l.skuNo} (${l.sizeCd})`], ["제조연월", ymText(l.manufacturedYm)], ["로트", l.stockLotNo], ["정상 / 불량", `${num(l.normalQty)} / ${num(l.defectiveQty)}`],
        ...(list.length ? [["불량 사유", list.map(([k, t]) => `${t} ${num(l.defectReason![k])}`).join(", ")] as [string, string]] : []), ...(l.reversedReceiptInspectionLineId != null ? [["종류", "정정으로 되돌린 줄"] as [string, string]] : []),
      ]} />
      {l.defectPhotoCnt > 0 && (
        <div className={styles.rowTools}>
          {Array.from({ length: l.defectPhotoCnt }, (_, i) => <a key={i} className={form.textLink} href={defectPhotoUrl(d.inspectionNo, l.receiptInspectionLineId, i + 1)} target="_blank" rel="noreferrer">{l.skuNo} 불량 사진 {i + 1} (새 창)</a>)}
        </div>
      )}
      {need && l.defectPhotoCnt === 0 && <p className={form.notice}>불량 사진이 필요합니다.</p>}
      {need && writable && (
        <div className={styles.filterRow}>
          <SelectField label="사진의 불량 사유" value={reason} onChange={setReason} list={list} empty="정하지 않음" />
          <label className={form.field}>
            <span>불량 사진 올리기 (JPG, PNG)</span>
            <input type="file" className={form.control} accept="image/jpeg,image/png" disabled={up.isPending} onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ""; if (f) up.mutate(f); }} />
          </label>
        </div>
      )}
      {up.error ? <p className={form.alert} role="alert">{errorText(up.error)}</p> : null}
    </article>
  );
}

type D = { d: InspectionDetail; onClose: () => void; onDone: (t: string) => void };
function CompleteDialog({ d, onClose, onDone }: D) {
  const sum = (k: "normalQty" | "defectiveQty") => d.lines.reduce((n, l) => n + l[k], 0);
  const left = d.targets.reduce((n, t) => n + (t.uninspectedQty ?? 0), 0) - sum("normalQty") - sum("defectiveQty");
  const a = useReceiptAction(() => completeInspection(d.inspectionNo, d.rowVer), (r) => onDone(r.applied === false ? "이미 완료한 검수입니다." : "검수를 완료했습니다. 정상 수량이 재고에 들어갔습니다."));
  return (
    <FormDialog id="inspection-complete" title="검수 완료" okText="검수 완료" ok busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      <InfoList rows={[["정상", `${num(sum("normalQty"))}개`], ["불량", `${num(sum("defectiveQty"))}개`], ["남겨 두는 수량", `${num(left)}개`]]} />
      <p className={form.small}>정상 수량이 바로 팔 수 있는 재고가 됩니다. 완료한 뒤에는 정정으로만 고칠 수 있습니다.</p>
    </FormDialog>
  );
}

function CorrectDialog({ d, onClose, onDone }: D) {
  const lines = d.lines.filter((l) => l.reversedReceiptInspectionLineId == null);
  const [id, setId] = useState(lines.length === 1 ? String(lines[0].receiptInspectionLineId) : "");
  const line = lines.find((l) => String(l.receiptInspectionLineId) === id);
  const [normal, setNormal] = useState("");
  const [defects, setDefects] = useState<Record<string, string>>({});
  const [reason, setReason] = useState("");
  const a = useReceiptAction((b: Parameters<typeof correctInspection>[1]) => correctInspection(d.inspectionNo, b), () => onDone("검수를 정정했습니다. 새로 불량이 된 줄에는 사진을 올려 주세요."));
  const ok = !!line && normal.trim() !== "" && N.test(normal.trim()) && Object.values(defects).every((x) => N.test(x.trim())) && !!reason.trim();
  return (
    <FormDialog id="inspection-correct" title="검수 정정" okText="정정" wide ok={ok} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ reason: reason.trim(), lines: [{ receiptInspectionLineId: Number(id), normalQty: int(normal), defectiveQty: defectSum(defects), defectReasons: reasons(defects) }] })}>
      <p className={form.small}>한 줄씩, 더하거나 뺄 수량이 아니라 맞는 수량을 적습니다. 처음 결과는 그대로 남습니다. 이미 팔렸거나 주문에 잡힌 만큼은 정상 수량을 줄일 수 없습니다.</p>
      <SelectField label="정정할 줄" value={id} onChange={setId} empty="고르세요" list={lines.map((l) => [String(l.receiptInspectionLineId), `${l.skuNo}, ${ymText(l.manufacturedYm)}, 정상 ${l.normalQty} / 불량 ${l.defectiveQty}`] as const)} />
      <label className={form.field}><span>맞는 정상 수량</span><input className={form.control} inputMode="numeric" maxLength={7} value={normal} onChange={(e) => setNormal(e.target.value)} /></label>
      <p className={form.small}>맞는 불량 수량: 합계 {num(defectSum(defects))}개</p>
      <DefectFields name="정정" value={defects} onChange={setDefects} />
      <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={167} />
    </FormDialog>
  );
}
