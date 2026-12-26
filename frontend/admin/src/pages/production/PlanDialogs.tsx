import { useState } from "react";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { COST_METHOD } from "../../config/codes";
import { date, daysAgo, num, won } from "../../lib/format";
import {
  approveSeasonPlan, approveTargetCost, createPlan, createSeasonPlan, createTargetCost, editPlan, editSeasonPlan, planStep, useProductionAction, type CostForm, type PlanDetail, type PlanForm, type SeasonForm, type SeasonPlan, type TargetCost,
} from "../../lib/production";
import { errorText } from "../../lib/errors";
import { useMasters } from "../../lib/productionOptions";
import form from "../../components/ui/Form.module.css";

// 생산 계획, 시즌 계획, 목표 원가 창 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-3~4-5)
type Close = { onClose: () => void; onDone: (text: string) => void };
const POS = /^[1-9]\d{0,6}$/, INT = /^\d{1,9}$/, WON = /^\d{1,15}$/;
const orNull = (x: string) => (x.trim() === "" ? null : x.trim());
const Text = ({ label: name, value, onChange, max, numeric }: { label: string; value: string; onChange: (v: string) => void; max: number; numeric?: boolean }) => <label className={form.field}><span>{name}</span><input className={form.control} maxLength={max} inputMode={numeric ? "numeric" : undefined} value={value} onChange={(e) => onChange(e.target.value)} /></label>;
const Day = ({ label: name, value, onChange, min }: { label: string; value: string; onChange: (v: string) => void; min?: string }) => <label className={form.field}><span>{name}</span><input type="date" className={form.control} min={min} value={value} onChange={(e) => onChange(e.target.value)} /></label>;

export function PlanFormDialog({ p, onClose, onDone }: { p?: PlanDetail; onClose: () => void; onDone: (text: string, id: number) => void }) {
  const [v, setV] = useState({ style: p?.styleNo ?? "", qty: p ? String(p.plannedQty) : "", dt: p ? date(p.targetInboundDt) : "", re: p ? p.reorderYn : "", why: p?.planReasonCn ?? "", reason: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const approvedOnce = p?.initialPlannedQty != null, past = !!v.dt && v.dt < daysAgo(0);
  const ok = !!v.style.trim() && POS.test(v.qty) && Number(v.qty) <= 1_000_000 && !!v.dt && !past && (!approvedOnce || !!v.reason.trim());
  const m = useProductionAction((b: PlanForm) => (p ? editPlan(p, b, orNull(v.reason)) : createPlan(v.style.trim(), b)), (r: PlanDetail) => onDone(p ? "계획을 고쳤습니다. 다시 승인을 받아야 합니다." : `${r.productionRoundSn}차 계획을 작성했습니다.`, r.productionPlanId));
  return (
    <FormDialog id="plan" title={p ? "생산 계획 고치기" : "생산 계획 작성"} okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate({ plannedQty: Number(v.qty), targetInboundDt: v.dt, reorder: v.re === "" ? null : v.re === "Y", planReasonCn: orNull(v.why) })}>
      {p ? <p>{p.styleNm} {p.productionRoundSn}차</p> : <><Text label="품번" value={v.style} onChange={(x) => set("style")(x.toUpperCase())} max={20} /><p className={form.small}>몇 차인지는 저장할 때 정해집니다.</p></>}
      <Text label="계획 수량 (장)" value={v.qty} onChange={set("qty")} max={7} numeric />
      <Day label="목표 입고일" value={v.dt} onChange={set("dt")} min={daysAgo(0)} />
      {past && <p className={form.alert} role="alert">목표 입고일은 오늘이나 그 뒤여야 합니다.</p>}
      <SelectField label="더 만드는 것인가 (리오더)" value={v.re} onChange={set("re")} empty={p ? undefined : "저절로 (2차부터 리오더)"} list={[["Y", "리오더"], ["N", "아님"]]} />
      <MemoField label="계획 사유" value={v.why} onChange={set("why")} maxLength={334} />
      {approvedOnce && <MemoField label="고치는 까닭 (필수)" value={v.reason} onChange={set("reason")} maxLength={334} />}
      {approvedOnce && <p className={form.small}>승인이 풀립니다. 처음 승인한 수량과 날짜는 남습니다.</p>}
    </FormDialog>
  );
}

export function PlanStepDialog({ p, step, onClose, onDone }: Close & { p: PlanDetail; step: "approve" | "close" | "cancel" }) {
  const [why, setWhy] = useState("");
  const t = { approve: ["생산 계획 승인", "승인", "승인했습니다. 이제 발주할 수 있습니다."], close: ["생산 계획 끝내기", "끝내기", "생산 계획을 끝냈습니다."], cancel: ["생산 계획 취소", "계획 취소", "생산 계획을 취소했습니다."] }[step];
  const m = useProductionAction(() => planStep(p, step, step === "cancel" ? why.trim() : undefined), () => onDone(t[2]));
  return (
    <FormDialog id="plan-step" title={t[0]} okText={t[1]} ok={step !== "cancel" || !!why.trim()} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{p.styleNm} {p.productionRoundSn}차, {num(p.plannedQty)}장, 목표 입고 {date(p.targetInboundDt)}</p>
      {step === "approve" && (p.initialPlannedQty == null ? <p className={form.small}>이 수량과 날짜가 처음 승인한 값으로 남습니다.</p> : <p className={form.small}>처음 승인한 값은 {num(p.initialPlannedQty)}장, {date(p.initialTargetInboundDt)}입니다. 이번에 승인해도 바뀌지 않습니다.</p>)}
      {step === "close" && <p className={form.small}>계획 {num(p.plannedQty)}장, 발주 {num(p.orderedQty)}장, 입고 {num(p.receivedQty)}장. 끝낸 계획은 다시 열 수 없습니다.</p>}
      {step === "cancel" && <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={334} />}
    </FormDialog>
  );
}

export function SeasonFormDialog({ p, onClose, onDone }: Close & { p?: SeasonPlan }) {
  const o = useMasters();
  const [v, setV] = useState({ season: "", brand: "", budget: p ? String(p.purchaseBudgetAmt) : "", styles: p?.plannedStyleCnt == null ? "" : String(p.plannedStyleCnt), qty: p?.plannedProductionQty == null ? "" : String(p.plannedProductionQty), design: p?.designFreezeTargetDt?.slice(0, 10) ?? "", first: p?.firstInboundTargetDt?.slice(0, 10) ?? "", re: p?.reorderRequestDeadlineDt?.slice(0, 10) ?? "", reason: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((s) => ({ ...s, [k]: x }));
  const budget = !!p && WON.test(v.budget) && Number(v.budget) !== p.purchaseBudgetAmt, cnt = (x: string) => x === "" || INT.test(x);
  const ok = (!!p || (!!v.season && !!v.brand)) && WON.test(v.budget) && cnt(v.styles) && cnt(v.qty) && (!budget || !!v.reason.trim());
  const m = useProductionAction((b: SeasonForm) => (p ? editSeasonPlan(p, b, budget ? v.reason.trim() : null) : createSeasonPlan(Number(v.season), Number(v.brand), b)), () => onDone(p ? "시즌 계획을 고쳤습니다. 다시 승인을 받아야 합니다." : "시즌 계획을 작성했습니다."));
  return (
    <FormDialog id="season-plan" title={p ? "시즌 계획 고치기" : "시즌 계획 작성"} okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ purchaseBudgetAmt: Number(v.budget), plannedStyleCnt: v.styles === "" ? null : Number(v.styles), plannedProductionQty: v.qty === "" ? null : Number(v.qty), designFreezeTargetDt: orNull(v.design), firstInboundTargetDt: orNull(v.first), reorderRequestDeadlineDt: orNull(v.re) })}>
      {p ? <p>{p.seasonCd} {p.brandNm}</p> : (
        <>
          {(o.note || o.error) && <p className={form.alert} role="alert">{o.note ?? errorText(o.error)}</p>}
          <SelectField label="시즌" value={v.season} onChange={set("season")} empty="고르세요" list={o.seasons} />
          <SelectField label="브랜드" value={v.brand} onChange={set("brand")} empty="고르세요" list={o.brands} />
        </>
      )}
      <Text label="매입 예산 (원)" value={v.budget} onChange={set("budget")} max={15} numeric />
      <Text label="계획 스타일 수 (있으면)" value={v.styles} onChange={set("styles")} max={9} numeric />
      <Text label="계획 생산 수량 (있으면)" value={v.qty} onChange={set("qty")} max={9} numeric />
      <Day label="디자인 확정 목표일 (있으면)" value={v.design} onChange={set("design")} />
      <Day label="첫 입고 목표일 (있으면)" value={v.first} onChange={set("first")} />
      <Day label="리오더 요청 마감일 (있으면)" value={v.re} onChange={set("re")} />
      {budget && <MemoField label="예산을 바꾸는 까닭 (필수)" value={v.reason} onChange={set("reason")} maxLength={334} />}
    </FormDialog>
  );
}
export function SeasonApproveDialog({ p, onClose, onDone }: Close & { p: SeasonPlan }) {
  const m = useProductionAction(() => approveSeasonPlan(p), () => onDone("시즌 계획을 승인했습니다."));
  return <FormDialog id="season-approve" title="시즌 계획 승인" okText="승인" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}><p>{p.seasonCd} {p.brandNm}, 매입 예산 {won(p.purchaseBudgetAmt)}</p></FormDialog>;
}

const COSTS = [["fabricCostAmt", "원단비"], ["trimCostAmt", "부자재비"], ["laborCostAmt", "공임"], ["expectedLandedCostAmt", "예상 부대비"], ["otherCostAmt", "기타"]] as const;
export function CostFormDialog({ styleNo, last, onClose, onDone }: Close & { styleNo: string; last?: TargetCost }) {
  const [method, setMethod] = useState(last?.productionMethodCd ?? ""), [sale, setSale] = useState(last ? String(last.targetSalePriceAmt) : ""), [why, setWhy] = useState(""), [memo, setMemo] = useState("");
  const [c, setC] = useState<Record<string, string>>(() => Object.fromEntries(COSTS.map(([k]) => [k, last ? String(last[k]) : ""])));
  const all = COSTS.every(([k]) => WON.test(c[k])), sum = COSTS.reduce((n, [k]) => n + (WON.test(c[k]) ? Number(c[k]) : 0), 0);
  const m = useProductionAction((b: CostForm) => createTargetCost(styleNo, b), () => onDone("새 판을 만들었습니다. 승인을 받아야 씁니다."));
  return (
    <FormDialog id="target-cost" title={last ? `목표 원가 ${last.costVer + 1}판 만들기` : "목표 원가 1판 만들기"} okText="만들기" ok={!!method && WON.test(sale) && all && sum > 0 && !!why.trim()} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ productionMethodCd: method, versionReasonCn: why.trim(), targetSalePriceAmt: Number(sale), ...(Object.fromEntries(COSTS.map(([k]) => [k, Number(c[k])])) as Pick<CostForm, (typeof COSTS)[number][0]>), memoCn: orNull(memo) })}>
      <p className={form.small}>앞 판은 고치지 않고 남습니다.{last && ` ${last.costVer}판의 값을 채워 두었습니다.`}</p>
      <SelectField label="생산 방식" value={method} onChange={setMethod} empty="고르세요" list={COST_METHOD} />
      {COSTS.map(([k, t]) => <Text key={k} label={`${t} (한 장, 원)`} value={c[k]} onChange={(x) => setC((o) => ({ ...o, [k]: x }))} max={15} numeric />)}
      <p role="status">합계 {won(sum)} (저장하면 서버가 다시 더합니다)</p>
      <Text label="목표 판매가 (원)" value={sale} onChange={setSale} max={15} numeric />
      <MemoField label="만드는 까닭 (필수)" value={why} onChange={setWhy} maxLength={334} />
      <MemoField label="메모" value={memo} onChange={setMemo} maxLength={334} />
    </FormDialog>
  );
}
export function CostApproveDialog({ c, onClose, onDone }: Close & { c: TargetCost }) {
  const m = useProductionAction(() => approveTargetCost(c.styleTargetCostId), () => onDone(`${c.costVer}판을 승인했습니다.`));
  return <FormDialog id="cost-approve" title="목표 원가 승인" okText="승인" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}><p>{c.costVer}판, 한 장 {won(c.targetCostAmt)}, 목표 판매가 {won(c.targetSalePriceAmt)}</p></FormDialog>;
}
