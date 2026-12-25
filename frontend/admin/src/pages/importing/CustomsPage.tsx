import { useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { errorText } from "../../lib/errors";
import { date, daysAgo, num, won } from "../../lib/format";
import { fetchCargoShipment, fetchImportOptions, shipmentStep, useImportAction, type CustomsForm, type CustomsItem, type ShipmentDetail } from "../../lib/importing";
import { can, useMe } from "../../lib/session";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 수입신고 적기 (4차, 30번, IM-1594 A). 신고필증을 보고 상품마다 적는다. 덜 적은 채로도 저장되지만 한 상품은 다 채우거나 다 비운다
const WON = /^\d{1,15}$/;
const FIELDS = [
  ["hsCodeNo", "세번 (숫자 6~10자리)"], ["customsDutyRt", "관세율 (%)"], ["dutyRateEvidenceCn", "관세율 확인 근거"], ["goodsCustomsAmt", "상품 대가 (원)"], ["freightCustomsAmt", "운임 (원)"], ["insuranceCustomsAmt", "보험료 (원)"],
  ["providedMaterialCustomsAmt", "사급 자재 (원)"], ["otherCustomsAmt", "기타 (원)"], ["customsDutyAmt", "관세 (원)"], ["importVatAmt", "부가세 (원)"],
] as const;
type Key = (typeof FIELDS)[number][0];
type Draft = Record<Key, string>;
const PARTS: Key[] = ["goodsCustomsAmt", "freightCustomsAmt", "insuranceCustomsAmt", "providedMaterialCustomsAmt", "otherCustomsAmt"];
const blank = (d: Draft) => FIELDS.every(([k]) => d[k].trim() === "");
const valid = (k: Key, x: string) => (k === "hsCodeNo" ? /^\d{6,10}$/.test(x.replace(/[.\s-]/g, "")) : k === "customsDutyRt" ? /^\d{1,3}(\.\d{1,2})?$/.test(x) && Number(x) <= 100 : k === "dutyRateEvidenceCn" ? !!x.trim() : WON.test(x));
const wrong = (d: Draft) => (blank(d) ? [] : FIELDS.filter(([k]) => !valid(k, d[k].trim())).map(([, t]) => t.replace(/ \(.*/, "")));
const n = (x: string) => (WON.test(x) ? Number(x) : 0);

export function CustomsPage() {
  const id = useParams().shipmentId!;
  const { data: me } = useMe();
  const { data: s, error, isLoading } = useQuery({ queryKey: ["cargoShipment", id], queryFn: () => fetchCargoShipment(id) });
  if (!can(me, "SCM_IMPORT_COST", "WRITE")) return <Forbidden />;
  if (isLoading) return <Loading />;
  const back = <Link className={styles.back} to={`/cargo-shipments/${id}`}>{s?.billOfLadingNo ?? "선적"}</Link>;
  if (!s) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p></>;
  if (s.stageCd === "CLEARED") return <>{back}<p className={form.alert} role="alert">통관을 끝낸 선적은 고칠 수 없습니다.</p></>;
  return <>{back}<h1 className={styles.title}>수입신고 적기</h1><Editor s={s} /></>;
}

function Editor({ s: first }: { s: ShipmentDetail }) {
  const navigate = useNavigate();
  const [s] = useState(first);   // 연 때의 것. 뒤에서 바뀌면 서버가 409로 막고, 쓴 글은 남는다
  const opt = useQuery({ queryKey: ["importOptions", ""], queryFn: () => fetchImportOptions() });
  const str = (x: unknown) => (x == null ? "" : String(x));
  const [h, setH] = useState({ no: s.importDeclarationNo ?? "", dt: date(s.declaredDt) === "-" ? "" : date(s.declaredDt), broker: str(s.customsBrokerVendorId), value: str(s.customsValueKrwAmt), duty: str(s.customsDutyAmt), vat: str(s.importVatAmt) });
  const [rows, setRows] = useState<Record<number, Draft>>(() => Object.fromEntries(s.items.map((i) => [i.cargoShipmentItemId, Object.fromEntries(FIELDS.map(([k]) => [k, str(i[k])])) as Draft])));
  const setHead = (k: keyof typeof h) => (x: string) => setH((o) => ({ ...o, [k]: k === "no" ? x.toUpperCase() : x }));
  const setCell = (id: number, k: Key) => (x: string) => setRows((o) => ({ ...o, [id]: { ...o[id], [k]: x } }));
  const m = useImportAction((b: CustomsForm) => shipmentStep(s, "/customs", { customs: b }), () => navigate(`/cargo-shipments/${s.cargoShipmentId}`));
  const used = s.items.filter((i) => !blank(rows[i.cargoShipmentItemId])), bads = s.items.map((i) => ({ i, w: wrong(rows[i.cargoShipmentItemId]) })).filter((x) => x.w.length > 0);
  // 앞서 저장한 상품을 비우면 서버는 그대로 두므로, 비워서 지울 수 있는 것처럼 보이지 않게 막는다
  const wiped = s.items.find((i) => i.customsValueKrwAmt != null && blank(rows[i.cargoShipmentItemId]));
  const sum = (ks: Key[]) => used.reduce((t, i) => t + ks.reduce((a, k) => a + n(rows[i.cargoShipmentItemId][k]), 0), 0);
  const totals = [["과세가격", h.value, sum(PARTS)], ["관세", h.duty, sum(["customsDutyAmt"])], ["부가세", h.vat, sum(["importVatAmt"])]] as const;
  const dep = s.departedAt.slice(0, 10), dtBad = !!h.dt && (h.dt < dep || h.dt > daysAgo(0));
  const ok = /^[A-Z0-9-]{4,20}$/.test(h.no.trim()) && !!h.dt && !dtBad && !!h.broker && [h.value, h.duty, h.vat].every((x) => WON.test(x)) && bads.length === 0 && !wiped;
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!ok || m.isPending) return;
    m.mutate({
      importDeclarationNo: h.no.trim(), declaredDt: h.dt, customsBrokerVendorId: Number(h.broker), customsValueKrwAmt: Number(h.value), customsDutyAmt: Number(h.duty), importVatAmt: Number(h.vat),
      items: used.map((i) => { const d = rows[i.cargoShipmentItemId]; return { cargoShipmentItemId: i.cargoShipmentItemId, ...Object.fromEntries(FIELDS.map(([k]) => [k, k === "hsCodeNo" ? d[k].replace(/[.\s-]/g, "") : k === "dutyRateEvidenceCn" ? d[k].trim() : Number(d[k])])) } as CustomsItem; }),
    });
  };
  const box = (name: string, value: string, onChange: (x: string) => void, max: number, mode?: "numeric" | "decimal") => <label className={form.field} key={name}><span>{name}</span><input className={form.control} maxLength={max} inputMode={mode} value={value} onChange={(e) => onChange(e.target.value)} /></label>;
  return (
    <form onSubmit={submit} aria-label="수입신고">
      <SectionCard title="신고필증">
        {opt.error && <p className={form.alert} role="alert">관세사를 읽지 못했습니다. {errorText(opt.error)}</p>}
        <div className={styles.dialogForm}>
          {box("수입신고번호", h.no, setHead("no"), 20)}
          <label className={form.field}><span>신고일</span><input type="date" className={form.control} min={dep} max={daysAgo(0)} value={h.dt} onChange={(e) => setHead("dt")(e.target.value)} /></label>
          {dtBad && <p className={form.alert} role="alert">신고일은 출항일부터 오늘까지여야 합니다.</p>}
          <SelectField label="관세사" value={h.broker} onChange={setHead("broker")} empty="고르세요" list={(opt.data?.vendors ?? []).filter((x) => x.vendorTypeCd === "CUSTOMS_BROKER").map((x) => [String(x.externalVendorId), x.vendorNm] as const)} />
          {box("과세가격 합계 (원)", h.value, setHead("value"), 15, "numeric")}
          {box("관세 합계 (원)", h.duty, setHead("duty"), 15, "numeric")}
          {box("부가세 합계 (원)", h.vat, setHead("vat"), 15, "numeric")}
          <p className={form.small}>과세환율은 신고일의 것을 서버가 넣습니다. 그날의 환율이 없거나 확인 전이면 저장되지 않습니다. <Link className={form.textLink} to="/exchange-rates?unverifiedOnly=true">확인을 기다리는 환율</Link></p>
        </div>
      </SectionCard>
      <SectionCard title="상품마다">
        {s.items.map((i) => {
          const d = rows[i.cargoShipmentItemId];
          return (
            <fieldset key={i.cargoShipmentItemId} className={form.fieldset}>
              <legend className={form.legend}>{i.styleNm} {i.colorNm} / {i.sizeCd} ({i.skuNo}, {num(i.shippedQty)}개)</legend>
              <div className={styles.dialogForm}>{FIELDS.map(([k, t]) => box(t, d[k], setCell(i.cargoShipmentItemId, k), k === "dutyRateEvidenceCn" ? 167 : 15, k === "dutyRateEvidenceCn" ? undefined : k === "customsDutyRt" ? "decimal" : "numeric"))}</div>
              <p className={form.small}>{blank(d) ? "비워 두면 이 상품은 나중에 적습니다." : `과세가격 ${won(PARTS.reduce((a, k) => a + n(d[k]), 0))}`}</p>
            </fieldset>
          );
        })}
      </SectionCard>
      <SectionCard title="합계 확인">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="합계 확인">
          <table className={table.table}>
            <thead><tr><th scope="col">합계</th><th scope="col" className={table.num}>신고필증</th><th scope="col" className={table.num}>상품 합계</th><th scope="col" className={table.num}>차이</th></tr></thead>
            <tbody>{totals.map(([t, head, all]) => <tr key={t}><th scope="row">{t}</th><td className={table.num}>{WON.test(head) ? won(Number(head)) : "-"}</td><td className={table.num}>{won(all)}</td><td className={table.num}>{WON.test(head) ? won(all - Number(head)) : "-"}</td></tr>)}</tbody>
          </table>
        </div>
        <p className={form.small}>차이가 있어도 저장은 됩니다. 통관 완료는 차이가 모두 0이어야 할 수 있습니다.</p>
        {bads.length > 0 && <p className={form.alert} role="alert">{bads[0].i.skuNo}에서 확인할 칸: {bads[0].w.join(", ")}{bads.length > 1 && ` (그 밖에 ${bads.length - 1}줄)`}. 한 상품은 모두 채우거나 모두 비웁니다.</p>}
        {wiped && <p className={form.alert} role="alert">{wiped.skuNo}은 이미 저장한 상품이라 비울 수 없습니다. 맞는 값으로 고치세요.</p>}
        {m.error != null && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <div className={styles.buttons}><button type="submit" className={styles.search} disabled={!ok || m.isPending}>{m.isPending ? "저장 중…" : "저장"}</button></div>
      </SectionCard>
    </form>
  );
}
