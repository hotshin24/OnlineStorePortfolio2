import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { DateTimeField, MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { LANDED_COST_TYPE, RATE_TYPE, TRADE_CURRENCY } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, daysAgo, isAmount, nowLocal, num } from "../../lib/format";
import { cancelCharge, correctRate, createCharge, createRate, draftOf, fetchImportOptions, fine, shipmentStep, toTransport, transportProblem, useImportAction, verifyRate, type Charge, type ChargeForm, type Rate, type ShipmentDetail } from "../../lib/importing";
import { TransportFields } from "./TransportFields";
import form from "../../components/ui/Form.module.css";

// 선적, 부대비 청구, 환율의 처리 창 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-8)
type Close = { onClose: () => void; onDone: (text: string) => void };
const POS = /^[1-9]\d{0,8}$/, RATE = /^\d{1,7}(\.\d{1,4})?$/;
const Day = ({ label: name, value, onChange, max, min }: { label: string; value: string; onChange: (v: string) => void; max?: string; min?: string }) => <label className={form.field}><span>{name}</span><input type="date" className={form.control} min={min} max={max} value={value} onChange={(e) => onChange(e.target.value)} /></label>;
const Text = ({ label: name, value, onChange, max, mode }: { label: string; value: string; onChange: (v: string) => void; max: number; mode?: "numeric" | "decimal" }) => <label className={form.field}><span>{name}</span><input className={form.control} maxLength={max} inputMode={mode} value={value} onChange={(e) => onChange(e.target.value)} /></label>;
const Bad = ({ text }: { text?: string | null | false }) => (text ? <p className={form.alert} role="alert">{text}</p> : null);

export function TransportDialog({ s, onClose, onDone }: Close & { s: ShipmentDetail }) {
  const opt = useQuery({ queryKey: ["importOptions", ""], queryFn: () => fetchImportOptions() });
  const [v, setV] = useState(() => draftOf(s));
  const problem = transportProblem(v, nowLocal());
  const m = useImportAction(() => shipmentStep(s, "", { shipment: { ...toTransport(v), departedAt: s.departedAt } }), () => onDone("운송 내용을 고쳤습니다."));
  return (
    <FormDialog id="cargo-transport" title="운송 내용 고치기" okText="저장" ok={problem === null} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <TransportFields v={v} onChange={setV} vendors={opt.data?.vendors ?? []} fixed />
      <Bad text={opt.error ? `포워더를 읽지 못했습니다. ${errorText(opt.error)}` : problem} />
      <p className={form.small}>도착 예정이 입고 예정일보다 늦으면 입고 예정일도 그날로 미뤄집니다.</p>
    </FormDialog>
  );
}

export function CorrectShipmentDialog({ s, onClose, onDone }: Close & { s: ShipmentDetail }) {
  const [dep, setDep] = useState(s.departedAt.slice(0, 16)), [why, setWhy] = useState(""), [q, setQ] = useState<Record<number, string>>({});
  const items = s.items.filter((i) => q[i.cargoShipmentItemId] !== undefined && q[i.cargoShipmentItemId] !== String(i.shippedQty));
  const moved = dep !== s.departedAt.slice(0, 16), bad = items.find((i) => !POS.test(q[i.cargoShipmentItemId]));
  const m = useImportAction(() => shipmentStep(s, "/correct", { departedAt: moved ? dep : null, items: items.map((i) => ({ cargoShipmentItemId: i.cargoShipmentItemId, shippedQty: Number(q[i.cargoShipmentItemId]) })), reason: why.trim() }), () => onDone("정정했습니다. FOB와 CIF의 매입도 함께 바뀌었습니다."));
  return (
    <FormDialog id="cargo-correct" title="출항 일시와 수량 정정" okText="정정" ok={!!dep && dep <= nowLocal() && (moved || items.length > 0) && !bad && !!why.trim()} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <DateTimeField label="출항 일시" value={dep} onChange={setDep} />
      {s.items.map((i) => <Text key={i.cargoShipmentItemId} label={`${i.skuNo} 실은 수량 (지금 ${num(i.shippedQty)})`} max={9} mode="numeric" value={q[i.cargoShipmentItemId] ?? String(i.shippedQty)} onChange={(x) => setQ((o) => ({ ...o, [i.cargoShipmentItemId]: x }))} />)}
      <Bad text={bad && `${bad.skuNo}의 수량은 1 이상입니다. 줄을 없앨 수는 없습니다.`} />
      <MemoField label="고치는 까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}

export function ArriveCargoDialog({ s, onClose, onDone }: Close & { s: ShipmentDetail }) {
  const [at, setAt] = useState(s.arrivedAt?.slice(0, 16) ?? nowLocal());
  const bad = !!at && (at < s.departedAt.slice(0, 16) || at > nowLocal());
  const m = useImportAction(() => shipmentStep(s, "/arrive", { arrivedAt: at }), () => onDone("도착 일시를 적었습니다."));
  return (
    <FormDialog id="cargo-arrive" title="항구 도착" okText="저장" ok={!!at && !bad} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>출항 {dateTime(s.departedAt)}</p>
      <DateTimeField label="도착 일시" value={at} onChange={setAt} />
      <Bad text={bad && "도착 일시는 출항부터 지금까지여야 합니다."} />
      <p className={form.small}>항구에 닿은 때입니다. 창고에 들어온 것은 입고에서 따로 적습니다.</p>
    </FormDialog>
  );
}

export function ClearDialog({ s, onClose, onDone }: Close & { s: ShipmentDetail }) {
  const [dt, setDt] = useState(daysAgo(0)), [bill, setBill] = useState("");
  const from = date(s.declaredDt);
  const m = useImportAction(() => shipmentStep(s, "/clear", { clearedDt: dt, importTaxInvoiceNo: bill.trim() || null }), () => onDone("통관을 끝냈습니다."));
  return (
    <FormDialog id="cargo-clear" title="통관 완료" okText="통관 완료" ok={!!dt && dt >= from && dt <= daysAgo(0)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>완료한 뒤에는 선적과 관세를 고칠 수 없습니다.</p>
      <Day label="수입신고 수리일" value={dt} onChange={setDt} min={from} max={daysAgo(0)} />
      <Text label="수입세금계산서 번호 (있으면)" value={bill} onChange={setBill} max={40} />
    </FormDialog>
  );
}

const DIGITS = (c: string) => (c === "KRW" ? "원 단위" : c === "JPY" || c === "VND" ? "소수 없이" : "소수 2자리까지");
/** 부대비 청구 등록. 선적이나 발주 가운데 하나에 붙는다 */
export function ChargeDialog({ target, onClose, onDone }: Close & { target: { cargoShipmentId: number; name: string } | { purchaseOrderNo: string; name: string } }) {
  const opt = useQuery({ queryKey: ["importOptions", ""], queryFn: () => fetchImportOptions() });
  const [v, setV] = useState({ vendor: "", type: "", cur: "KRW", amt: "", vat: "0", no: "", sn: "1", billed: daysAgo(0), issued: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const ship = "cargoShipmentId" in target;
  const ok = !!v.vendor && !!v.type && isAmount(v.amt, v.cur) && Number(v.amt) > 0 && isAmount(v.vat) && !!v.no.trim() && /^[1-9]\d{0,2}$/.test(v.sn) && !!v.billed;
  const m = useImportAction((b: ChargeForm) => createCharge(b), () => onDone("부대비 청구를 적었습니다."));
  return (
    <FormDialog id="charge-new" title="부대비 청구 등록" okText="등록" ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ ...(ship ? { cargoShipmentId: target.cargoShipmentId } : { purchaseOrderNo: target.purchaseOrderNo }), billingVendorId: Number(v.vendor), landedCostTypeCd: v.type, currencyCd: v.cur, chargeForeignAmt: Number(v.amt), vatAmt: Number(v.vat), evidenceNo: v.no.trim(), evidenceLineSn: Number(v.sn), billedDt: v.billed, evidenceIssuedDt: v.issued || null })}>
      <p>{ship ? "선적" : "발주"} {target.name}에 붙입니다.</p>
      <Bad text={opt.error && `업체를 읽지 못했습니다. ${errorText(opt.error)}`} />
      <SelectField label="청구한 업체" value={v.vendor} onChange={set("vendor")} empty="고르세요" list={(opt.data?.vendors ?? []).map((x) => [String(x.externalVendorId), x.vendorNm] as const)} />
      <SelectField label="비용 종류" value={v.type} onChange={set("type")} empty="고르세요" list={LANDED_COST_TYPE.filter(([c]) => ship || c !== "CUSTOMS_DUTY")} />
      <SelectField label="통화" value={v.cur} onChange={set("cur")} list={TRADE_CURRENCY} />
      <Text label={`청구 금액 (부가세 빼고, ${DIGITS(v.cur)})`} value={v.amt} onChange={set("amt")} max={16} mode="decimal" />
      {v.cur !== "KRW" && <p className={form.small}>원화 금액은 서버가 확인된 환율로 계산합니다.</p>}
      <Text label="부가세 (원)" value={v.vat} onChange={set("vat")} max={15} mode="numeric" />
      <Text label="청구서 번호" value={v.no} onChange={set("no")} max={40} />
      <Text label="청구서 줄 번호 (한 장을 둘로 나눠 적을 때만 2부터)" value={v.sn} onChange={set("sn")} max={3} mode="numeric" />
      <Day label="청구일" value={v.billed} onChange={set("billed")} max={daysAgo(0)} />
      <Day label="증빙 작성일 (있으면)" value={v.issued} onChange={set("issued")} max={daysAgo(0)} />
    </FormDialog>
  );
}

export function CancelChargeDialog({ c, onClose, onDone }: Close & { c: Charge }) {
  const [why, setWhy] = useState("");
  const m = useImportAction(() => cancelCharge(c, why.trim()), () => onDone("청구를 취소했습니다."));
  return (
    <FormDialog id="charge-cancel" title="부대비 청구 취소" okText="청구 취소" ok={!!why.trim()} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{c.billingVendorNm}, 청구서 {c.evidenceNo}</p>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}

const per = (c: string) => (c === "JPY" || c === "VND" ? 100 : 1);
export function RateDialog({ old, onClose, onDone }: Close & { old?: Rate }) {
  const [v, setV] = useState({ cur: old?.currencyCd ?? "", type: old?.exchangeRateTypeCd ?? "BASE_RATE", start: old ? date(old.applyStartDt) : daysAgo(0), end: "", notice: old ? date(old.rateNoticeDt) : daysAgo(0), val: "", why: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const customs = v.type === "CUSTOMS_RATE", end = customs ? v.end : v.start, days = v.start && end ? (Date.parse(end) - Date.parse(v.start)) / 86_400_000 : 0;
  const problem = v.notice && v.start && v.notice > v.start ? "고시일은 적용 시작일이나 그 전이어야 합니다." : customs && end && (days < 0 || days > 6) ? "과세환율의 적용 기간은 7일까지입니다." : old && v.val !== "" && Number(v.val) === old.exchangeRateVal && v.notice === date(old.rateNoticeDt) ? "바뀐 값이 없습니다." : null;
  const ok = !!v.cur && !!v.start && !!end && !!v.notice && v.notice <= daysAgo(0) && RATE.test(v.val) && Number(v.val) > 0 && Number(v.val) <= 1_000_000 && !problem && (!old || !!v.why.trim());
  const m = useImportAction(() => (old ? correctRate(old.exchangeRateId, { exchangeRateVal: Number(v.val), rateNoticeDt: v.notice, reason: v.why.trim() }) : createRate({ currencyCd: v.cur, exchangeRateTypeCd: v.type, applyStartDt: v.start, applyEndDt: end, rateNoticeDt: v.notice, exchangeRateVal: Number(v.val) })), () => onDone("적었습니다. 다른 사람이 확인해야 쓸 수 있습니다."));
  return (
    <FormDialog id="rate" title={old ? "환율 정정" : "환율 넣기"} okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {old ? <p>{old.currencyCd} {date(old.applyStartDt)}, 지금 {num(old.rateUnitQty)}단위에 {fine(old.exchangeRateVal)}원</p> : (
        <>
          <SelectField label="통화" value={v.cur} onChange={set("cur")} empty="고르세요" list={TRADE_CURRENCY.filter(([c]) => c !== "KRW")} />
          <SelectField label="종류" value={v.type} onChange={set("type")} list={RATE_TYPE} />
          <Day label={customs ? "적용 시작일" : "적용일"} value={v.start} onChange={set("start")} />
          {customs && <Day label="적용 종료일" value={v.end} onChange={set("end")} min={v.start} />}
        </>
      )}
      <Day label="고시일" value={v.notice} onChange={set("notice")} max={daysAgo(0)} />
      <Text label={`고시한 숫자 그대로${v.cur ? ` (${v.cur} ${per(v.cur)}단위에 몇 원)` : ""}`} value={v.val} onChange={set("val")} max={12} mode="decimal" />
      <Bad text={problem} />
      {old && <MemoField label="고치는 까닭 (필수)" value={v.why} onChange={set("why")} maxLength={167} />}
      <p className={form.small}>{old ? "정정한 값도 다른 사람이 확인해야 앞의 것을 대신합니다. 이미 확정한 거래의 환율은 바뀌지 않습니다." : "은행이나 관세청이 고시한 숫자를 보고 넣습니다. 넣은 사람은 확인할 수 없습니다."}</p>
    </FormDialog>
  );
}

export function VerifyRateDialog({ r, onClose, onDone }: Close & { r: Rate }) {
  const [v, setV] = useState("");
  const same = RATE.test(v) && Number(v) === r.exchangeRateVal;
  const m = useImportAction(() => verifyRate(r.exchangeRateId), () => onDone("확인했습니다. 이제 쓸 수 있습니다."));
  return (
    <FormDialog id="rate-verify" title="환율 확인" okText="확인" ok={same} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{r.currencyCd} {date(r.applyStartDt)}{r.applyEndDt !== r.applyStartDt && ` ~ ${date(r.applyEndDt)}`}, 고시일 {date(r.rateNoticeDt)}. 넣은 사람 {r.createdByNm ?? "-"}</p>
      <Text label={`고시를 직접 보고 ${num(r.rateUnitQty)}단위의 값을 적으세요`} value={v} onChange={setV} max={12} mode="decimal" />
      <Bad text={RATE.test(v) && !same && `넣은 값(${fine(r.exchangeRateVal)})과 다릅니다. 고시가 맞다면 확인하지 말고 정정하세요.`} />
    </FormDialog>
  );
}
