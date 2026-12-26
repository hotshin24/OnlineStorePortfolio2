import { useState } from "react";
import { DateTimeField, MemoField, PdfField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { CONFIRM_CHANNEL, FACTORY_INSPECTION_KIND, FACTORY_JUDGMENT, label, PRODUCTION_DELAY, PRODUCTION_STEP } from "../../config/codes";
import { date, daysAgo, nowLocal, num } from "../../lib/format";
import { addInspection, confirmDelivery, saveSchedule, useProductionAction, type ConfirmForm, type InspectForm, type StepForm, type Tracking } from "../../lib/production";
import { useVendorList } from "../../lib/productionOptions";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 공정 일정, 납기 확인, 공장 검품 창 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-9)
type Props = { t: Tracking; onClose: () => void; onDone: (text: string) => void };
const INT = /^\d{1,9}$/, POS = /^[1-9]\d{0,8}$/;
const orNull = (x: string) => (x.trim() === "" ? null : x.trim());
const Text = ({ label: name, value, onChange, max, numeric }: { label: string; value: string; onChange: (v: string) => void; max: number; numeric?: boolean }) => <label className={form.field}><span>{name}</span><input className={form.control} maxLength={max} inputMode={numeric ? "numeric" : undefined} value={value} onChange={(e) => onChange(e.target.value)} /></label>;
const Day = ({ label: name, value, onChange, max }: { label: string; value: string; onChange: (v: string) => void; max?: string }) => <label className={form.field}><span>{name}</span><input type="date" className={form.control} max={max} value={value} onChange={(e) => onChange(e.target.value)} /></label>;
const Bad = ({ text }: { text: string | null | false | undefined }) => (text ? <p className={form.alert} role="alert">{text}</p> : null);

type StepDraft = { code: string; vendor: string; vendorNm: string; planned: string; actual: string; qty: string; delay: string; memo: string; done: boolean };
export function ScheduleDialog({ t, onClose, onDone }: Props) {
  const vendors = useVendorList("PRODUCTION_SUPPLIER");
  const [first] = useState(t);
  const empty = (code: string): StepDraft => ({ code, vendor: "", vendorNm: "", planned: "", actual: "", qty: "", delay: "", memo: "", done: false });
  const [rows, setRows] = useState<StepDraft[]>(() => (first.schedule.length ? first.schedule.map((s) => ({ code: s.productionStepCd, vendor: s.stepSupplierVendorId == null ? "" : String(s.stepSupplierVendorId), vendorNm: s.stepSupplierNm ?? "", planned: s.plannedDt.slice(0, 10), actual: s.actualDt?.slice(0, 10) ?? "", qty: s.completedQty == null ? "" : String(s.completedQty), delay: s.delayReasonCd ?? "", memo: s.memoCn ?? "", done: !!s.actualDt })) : first.defaultSteps.map(empty)));
  const set = (i: number, k: keyof StepDraft) => (x: string) => setRows((o) => o.map((r, n) => (n === i ? { ...r, [k]: x } : r)));
  const left = PRODUCTION_STEP.filter(([c]) => !rows.some((r) => r.code === c));
  const bad = rows.find((r) => !r.planned || (r.actual && r.actual > daysAgo(0)) || (r.qty !== "" && !INT.test(r.qty)));
  const m = useProductionAction((b: StepForm[]) => saveSchedule(first.purchaseOrderNo, first.scheduleVer ?? null, b), () => onDone("공정 일정을 저장했습니다."));
  return (
    <FormDialog id="schedule" title={first.schedule.length ? "진행 적기" : "공정 일정 만들기"} okText="저장" ok={rows.length > 0 && !bad} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate(rows.map((r) => ({ productionStepCd: r.code, stepSupplierVendorId: r.vendor ? Number(r.vendor) : null, plannedDt: r.planned, actualDt: orNull(r.actual), completedQty: r.qty === "" ? null : Number(r.qty), delayReasonCd: orNull(r.delay), memoCn: orNull(r.memo) })))}>
      {rows.map((r, i) => {
        const name = label(PRODUCTION_STEP, r.code), list = r.vendor && !vendors.list.some(([v]) => v === r.vendor) ? [...vendors.list, [r.vendor, r.vendorNm] as const] : vendors.list;
        return (
          <fieldset key={r.code} className={form.fieldset}>
            <legend className={form.legend}>{i + 1}. {name}</legend>
            <Day label="예정일" value={r.planned} onChange={set(i, "planned")} />
            <Day label="끝난 날 (끝났으면)" value={r.actual} onChange={set(i, "actual")} max={daysAgo(0)} />
            <Text label="완료 수량 (있으면)" value={r.qty} onChange={set(i, "qty")} max={9} numeric />
            <SelectField label="맡은 곳" value={r.vendor} onChange={set(i, "vendor")} empty="발주 협력사" list={list} />
            <SelectField label="지연 까닭 (있으면)" value={r.delay} onChange={set(i, "delay")} empty="없음" list={PRODUCTION_DELAY} />
            <Text label="메모" value={r.memo} onChange={set(i, "memo")} max={334} />
            <div className={styles.buttons}>
              <button type="button" className={styles.toolSmall} disabled={i === 0} aria-label={`${name} 앞으로`} onClick={() => setRows((o) => { const a = [...o]; [a[i - 1], a[i]] = [a[i], a[i - 1]]; return a; })}>앞으로</button>
              <button type="button" className={styles.toolSmall} disabled={r.done} aria-label={`${name} 빼기`} onClick={() => setRows((o) => o.filter((_, n) => n !== i))}>빼기</button>
              {r.done && <span className={styles.muted}>끝난 단계는 뺄 수 없습니다.</span>}
            </div>
          </fieldset>
        );
      })}
      {left.length > 0 && <SelectField label="단계 더하기" value="" onChange={(c) => c && setRows((o) => [...o, empty(c)])} empty="고르면 끝에 더해집니다" list={left} />}
      {vendors.note && <p className={form.small}>{vendors.note}</p>}
      <Bad text={bad && `${label(PRODUCTION_STEP, bad.code)}의 예정일, 끝난 날(오늘까지), 완료 수량을 확인하세요.`} />
    </FormDialog>
  );
}

export function ConfirmDeliveryDialog({ t, onClose, onDone }: Props) {
  const open = t.inboundPlans.filter((p) => ["PLANNED", "PARTIALLY_RECEIVED"].includes(p.inboundPlanStatusCd));
  const [v, setV] = useState({ plan: open.length === 1 ? String(open[0].inboundPlanId) : "", at: nowLocal(), due: "", qty: "", delay: "", why: "", next: "", how: "" }), [file, setFile] = useState<File | null>(null);
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const p = open.find((x) => String(x.inboundPlanId) === v.plan), left = p ? p.plannedQty - p.receivedQty : 0;
  const late = !!p && !!v.due && v.due > date(p.initialPlannedDt), part = v.qty !== "" && Number(v.qty) !== left;
  const problem = v.at > nowLocal() ? "확인한 일시는 지금까지여야 합니다." : v.next && v.next <= v.at.slice(0, 10) ? "다음 확인일은 확인한 날보다 뒤여야 합니다." : p && v.qty !== "" && (!POS.test(v.qty) || Number(v.qty) > left) ? `확답 수량은 1~${num(left)}장입니다.` : null;
  const m = useProductionAction((b: ConfirmForm) => confirmDelivery(t.purchaseOrderNo, b, file), () => onDone(part ? "납기 확인을 적었습니다. 일부 수량이라 입고 예정일은 그대로입니다." : "납기 확인을 적었습니다."));
  return (
    <FormDialog id="confirm-delivery" title="납기 확인 적기" okText="저장" ok={!!p && !!v.at && !!v.due && !!v.how && !problem && (!late || !!v.delay)} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ inboundPlanId: p!.inboundPlanId, confirmedAt: v.at, confirmedDueDt: v.due, confirmedQty: v.qty === "" ? null : Number(v.qty), delayReasonCd: late ? v.delay : null, delayReasonCn: late ? orNull(v.why) : null, nextCheckDt: orNull(v.next), confirmationChannelCd: v.how })}>
      <Bad text={open.length === 0 && "남은 납품이 없습니다."} />
      <SelectField label="물건" value={v.plan} onChange={set("plan")} empty="고르세요" list={open.map((x) => [String(x.inboundPlanId), `${x.colorNm} / ${x.sizeCd}, 남은 ${num(x.plannedQty - x.receivedQty)}장, 지금 ${date(x.plannedDt)}`] as const)} />
      <DateTimeField label="확인한 일시" value={v.at} onChange={set("at")} />
      <SelectField label="확인한 방법" value={v.how} onChange={set("how")} empty="고르세요" list={CONFIRM_CHANNEL} />
      <Day label="협력사가 확답한 날" value={v.due} onChange={set("due")} />
      <Text label="그날 오는 수량 (남은 전부면 비움)" value={v.qty} onChange={set("qty")} max={9} numeric />
      {part && !problem && <p className={form.small}>일부 수량이면 기록만 남고 입고 예정일은 바뀌지 않습니다.</p>}
      {late && <SelectField label={`처음 날짜(${date(p.initialPlannedDt)})보다 늦어진 까닭`} value={v.delay} onChange={set("delay")} empty="고르세요" list={PRODUCTION_DELAY} />}
      {late && <MemoField label="자세한 까닭" value={v.why} onChange={set("why")} maxLength={334} />}
      <Day label="다음에 확인할 날 (있으면)" value={v.next} onChange={set("next")} />
      <PdfField label="증빙 PDF (있으면)" onChange={setFile} />
      <Bad text={problem} />
    </FormDialog>
  );
}

export function InspectionDialog({ t, onClose, onDone }: Props) {
  const agencies = useVendorList("INSPECTION_AGENCY");
  const [v, setV] = useState({ kind: "", at: nowLocal(), place: "", agency: "", aql: "", sample: "", defect: "", judge: "", memo: "" }), [kinds, setKinds] = useState<{ name: string; qty: string }[]>([]), [photos, setPhotos] = useState<File[]>([]);
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const used = kinds.filter((k) => k.name.trim() || k.qty), names = used.map((k) => k.name.trim());
  const problem = v.at > nowLocal() ? "검품한 일시는 지금까지여야 합니다." : POS.test(v.sample) && INT.test(v.defect) && Number(v.defect) > Number(v.sample) ? "불량 수량이 검사 수량보다 많습니다." : v.aql && !/^\d{1,2}(\.\d{1,3})?$/.test(v.aql) ? "AQL 기준은 2.5처럼 적으세요."
    : v.defect === "0" && used.length ? "불량이 없으면 유형을 비워 두세요." : used.some((k) => !k.name.trim() || !POS.test(k.qty)) || new Set(names).size !== names.length ? "불량 유형마다 이름과 1 이상의 수량을 한 번씩 적으세요." : photos.length > 10 ? "사진은 10장까지입니다." : null;
  const ok = !!v.kind && !!v.at && POS.test(v.sample) && INT.test(v.defect) && !!v.judge && (v.judge === "PASSED" || !!v.memo.trim()) && !problem;
  const m = useProductionAction((b: InspectForm) => addInspection(t.purchaseOrderNo, b, photos), () => onDone("공장 검품을 적었습니다."));
  return (
    <FormDialog id="factory-inspection" title="공장 검품 적기" okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ kindCd: v.kind, inspectedAt: v.at, placeCn: orNull(v.place), inspectionAgencyVendorId: v.agency ? Number(v.agency) : null, aqlLevelVal: orNull(v.aql), sampleQty: Number(v.sample), defectQty: Number(v.defect), judgmentCd: v.judge, defectTypes: Object.fromEntries(used.map((k) => [k.name.trim(), Number(k.qty)])), memoCn: orNull(v.memo) })}>
      <SelectField label="언제 본 것인가" value={v.kind} onChange={set("kind")} empty="고르세요" list={FACTORY_INSPECTION_KIND} />
      <DateTimeField label="검품한 일시" value={v.at} onChange={set("at")} />
      <Text label="장소 (있으면)" value={v.place} onChange={set("place")} max={67} />
      <SelectField label="검사한 곳" value={v.agency} onChange={set("agency")} empty="내가 직접" list={agencies.list} />
      {agencies.note && <p className={form.small}>{agencies.note}</p>}
      <Text label="검사 수량" value={v.sample} onChange={set("sample")} max={9} numeric />
      <Text label="불량 수량" value={v.defect} onChange={set("defect")} max={9} numeric />
      <Text label="AQL 기준 (있으면, 예 2.5)" value={v.aql} onChange={set("aql")} max={6} />
      {kinds.map((k, i) => (
        <div key={i} className={styles.pair}>
          <Text label={`불량 유형 ${i + 1}`} value={k.name} onChange={(x) => setKinds((o) => o.map((y, n) => (n === i ? { ...y, name: x } : y)))} max={30} />
          <Text label={`유형 ${i + 1} 수량`} value={k.qty} onChange={(x) => setKinds((o) => o.map((y, n) => (n === i ? { ...y, qty: x } : y)))} max={9} numeric />
        </div>
      ))}
      {kinds.length < 20 && <button type="button" className={styles.toolSmall} onClick={() => setKinds((o) => [...o, { name: "", qty: "" }])}>불량 유형 더하기</button>}
      <SelectField label="판정" value={v.judge} onChange={set("judge")} empty="고르세요" list={FACTORY_JUDGMENT} />
      <MemoField label={v.judge && v.judge !== "PASSED" ? "까닭 (필수)" : "메모"} value={v.memo} onChange={set("memo")} maxLength={334} />
      <label className={form.field}><span>사진 (JPG, PNG, 10장까지)</span><input type="file" multiple accept="image/jpeg,image/png" className={form.control} onChange={(e) => setPhotos([...(e.target.files ?? [])])} /></label>
      <Bad text={problem} />
    </FormDialog>
  );
}
