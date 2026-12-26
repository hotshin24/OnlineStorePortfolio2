import { useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { countriesWith, COUNTRY, INCOTERMS, label, PAYMENT_TERM, PRODUCTION_METHOD, TRADE_CURRENCY, WAREHOUSE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, daysAgo, num } from "../../lib/format";
import { fetchPlans } from "../../lib/production";
import { createOrder, editOrder, fetchOrderStyle, fetchPurchaseOrder, orderStep, uploadOrderDocument, useOrderAction, type OrderDetail, type OrderForm, type OrderStyle } from "../../lib/purchaseOrders";
import { can, useMe } from "../../lib/session";
import { fetchSupplier, fetchSuppliers } from "../../lib/suppliers";
import { Forbidden } from "../MenuPage";
import { EMPTY_ORDER_TERMS, OrderTermsFields, termsFilled, toTermsDraft, toTermsForm } from "./OrderTermsFields";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 발주 작성·고치기 (4차, 30번, 태그 트리 관리자화면/06 4-5). 줄 금액과 예정 금액은 저장한 뒤 서버 값으로 보인다.
type LineDraft = { qty: string; price: string; item: string };
const QTY = /^[1-9]\d{0,8}$/;
/** 단가: 원, 엔, 동은 정수, 나머지는 소수 4자리까지 */
const priceOk = (x: string, cur: string) => (["KRW", "JPY", "VND"].includes(cur) ? /^[1-9]\d{0,11}$/.test(x) : /^\d{1,9}(\.\d{1,4})?$/.test(x) && Number(x) > 0);

export function PurchaseOrderNewPage() {
  const { data: me } = useMe();
  if (!can(me, "SCM_PURCHASE_ORDER", "WRITE")) return <Forbidden />;
  return <OrderEditor />;
}

export function PurchaseOrderEditPage() {
  const { orderNo = "" } = useParams();
  const { data: me } = useMe();
  // 고치는 동안 다시 읽어 쓰던 글을 덮지 않는다. 남이 먼저 고친 것은 저장할 때 행 버전으로 막힌다
  const { data: o, error, isLoading } = useQuery({ queryKey: ["purchaseOrder", orderNo], queryFn: () => fetchPurchaseOrder(orderNo), refetchOnWindowFocus: false });
  const style = useQuery({ queryKey: ["orderStyle", o?.styleNo], queryFn: () => fetchOrderStyle(o!.styleNo!), enabled: !!o?.styleNo && o.actions.edit === null });
  if (!can(me, "SCM_PURCHASE_ORDER", "WRITE")) return <Forbidden />;
  if (isLoading || style.isLoading) return <Loading />;
  const back = <Link className={styles.back} to={`/purchase-orders/${orderNo}`}>발주 상세</Link>;
  if (!o || error) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p></>;
  if (o.actions.edit !== null) return <>{back}<h1 className={styles.title}>{o.purchaseOrderNo}</h1><p className={form.notice}>{o.actions.edit ?? "작성 중인 발주를 작성자 본인만 고칠 수 있습니다."}</p></>;
  if (!style.data) return <>{back}<p className={form.alert} role="alert">상품을 읽지 못했습니다. {errorText(style.error)}</p></>;
  return <OrderEditor o={o} first={style.data} />;
}

function OrderEditor({ o, first }: { o?: OrderDetail; first?: OrderStyle }) {
  const navigate = useNavigate();
  const { data: me } = useMe();
  const [supplier, setSupplier] = useState(o ? String(o.supplierVendorId) : "");
  const [styleNo, setStyleNo] = useState(o?.styleNo ?? "");
  const [style, setStyle] = useState<OrderStyle | undefined>(first);
  const [v, setV] = useState({
    method: o?.productionMethodCd ?? "", country: o?.manufacturingCountryCd ?? "KR", supplierStyleNo: o?.supplierStyleNo ?? "", dueDt: o?.dueDt ?? "", warehouse: o ? String(o.deliveryWarehouseId) : "1",
    term: o?.paymentTermCd ?? "", days: o ? String(o.paymentDayCnt) : "", cur: o?.currencyCd ?? "KRW", inc: o?.incotermsCd ?? "DOMESTIC", plan: o?.productionPlanId == null ? "" : String(o.productionPlanId),
  });
  const set = (k: keyof typeof v, x: string) => setV((p) => ({ ...p, [k]: x }));
  const [supplierCur, setSupplierCur] = useState(o?.currencyCd ?? "KRW");   // 협력사의 기본 통화. 외화면 원화를 골라도 그 뜻을 보내야 한다
  const [lines, setLines] = useState<Record<number, LineDraft>>(() => Object.fromEntries((o?.lines ?? []).map((l) => [l.skuId, { qty: String(l.orderQty), price: String(l.unitPriceAmt), item: l.supplierItemNo ?? "" }])));
  const setLine = (id: number, x: Partial<LineDraft>) => setLines((p) => ({ ...p, [id]: { ...(p[id] ?? { qty: "", price: "", item: "" }), ...x } }));
  const [terms, setTerms] = useState(() => (o ? toTermsDraft(o.documents[0]) : EMPTY_ORDER_TERMS));
  const [file, setFile] = useState<File | null>(null);

  const canSuppliers = can(me, "SCM_SUPPLIER");
  const suppliers = useQuery({ queryKey: ["suppliers", "tradeStatus=ACTIVE&size=100"], queryFn: () => fetchSuppliers(new URLSearchParams("tradeStatus=ACTIVE&size=100")), enabled: canSuppliers });
  const list = (suppliers.data?.items ?? []).map((s) => [String(s.externalVendorId), s.vendorNm] as const);
  if (o && !list.some(([id]) => id === String(o.supplierVendorId))) list.unshift([String(o.supplierVendorId), o.supplierNm]);
  const pickSupplier = async (id: string) => {
    setSupplier(id);
    const s = id ? await fetchSupplier(id).catch(() => null) : null;
    if (!s) return;
    setSupplierCur(s.tradeCurrencyCd ?? "KRW");
    setV((p) => ({ ...p, term: s.paymentTermCd, days: String(s.paymentDayCnt), method: s.defaultProductionMethodCd, cur: s.tradeCurrencyCd ?? "KRW", inc: s.incotermsCd ?? "DOMESTIC" }));
  };
  const find = useOrderAction(fetchOrderStyle, (s: OrderStyle) => {
    setStyle(s);
    if (s.styleNo !== style?.styleNo) {
      setLines({});
      setV((p) => ({ ...p, plan: "" }));
    }
  });
  const foreign = v.cur !== "KRW";
  const plans = useQuery({ queryKey: ["productionPlans", "ORDER", style?.styleNo], queryFn: () => fetchPlans(new URLSearchParams({ styleNo: style!.styleNo, status: "OPEN", size: "100" })), enabled: !!style });
  const planList: [string, string][] = (plans.data?.items ?? []).filter((p) => ["APPROVED", "ORDERED"].includes(p.productionPlanStatusCd)).map((p) => [String(p.productionPlanId), `${p.productionRoundSn}차 ${num(p.plannedQty)}장, 목표 입고 ${date(p.targetInboundDt)}`]);
  if (v.plan && !planList.some(([id]) => id === v.plan)) planList.unshift([v.plan, "지금 붙어 있는 계획"]);

  const rows = (style?.skus ?? []).map((k) => ({ k, d: lines[k.skuId] ?? { qty: "", price: "", item: "" } }));
  const used = rows.filter(({ d }) => d.qty.trim() || d.price.trim() || d.item.trim());
  const linesOk = used.length > 0 && used.every(({ d }) => QTY.test(d.qty.trim()) && priceOk(d.price.trim(), v.cur));
  const ok = !!supplier && !!style && style.styleNo === styleNo.trim() && !!v.method && !!v.dueDt && !!v.term && /^\d{1,3}$/.test(v.days.trim()) && (!foreign || !!v.plan) && linesOk && termsFilled(terms);
  const body = (): OrderForm => ({
    supplierVendorId: Number(supplier), styleNo: style!.styleNo, productionMethodCd: v.method, manufacturingCountryCd: v.country, supplierStyleNo: v.supplierStyleNo.trim() || null, dueDt: v.dueDt,
    deliveryWarehouseId: Number(v.warehouse), paymentTermCd: v.term, paymentDayCnt: Number(v.days),
    ...(foreign || supplierCur !== "KRW" || (o?.currencyCd ?? "KRW") !== "KRW" ? { currencyCd: v.cur, incotermsCd: foreign ? v.inc : "DOMESTIC" } : {}), ...(v.plan ? { productionPlanId: Number(v.plan) } : {}),
    lines: used.map(({ k, d }) => ({ skuId: k.skuId, supplierItemNo: d.item.trim() || null, orderQty: Number(d.qty), unitPriceAmt: Number(d.price) })), terms: toTermsForm(terms),
  });
  /** 저장 → 파일 → 결재 순서. 저장이 된 뒤에 막히면 발주는 이미 있으므로 상세로 보내고 까닭을 그곳에 보인다 (다시 눌러 두 번 만들지 않게) */
  const save = useOrderAction(async (submit: boolean) => {
    let d = o ? await editOrder(o.purchaseOrderNo, o.rowVer, body()) : await createOrder(body());
    try {
      if (file) d = await uploadOrderDocument(d.purchaseOrderNo, file);
      if (submit) d = await orderStep(d.purchaseOrderNo, "submit", { rowVer: d.rowVer });
    } catch (e) {
      return { no: d.purchaseOrderNo, failed: `발주는 저장했지만 다음 일이 되지 않았습니다. ${errorText(e)}` };
    }
    return { no: d.purchaseOrderNo, notice: submit ? "저장하고 결재를 올렸습니다." : "발주를 저장했습니다." };
  }, (r: { no: string; failed?: string; notice?: string }) => navigate(`/purchase-orders/${r.no}`, { replace: true, state: r }));
  const hasFile = !!file || !!o?.documents[0]?.hasFile;
  const go = (e: FormEvent, submit: boolean) => {
    e.preventDefault();
    if (ok && !save.isPending) save.mutate(submit);
  };
  const text = (k: keyof typeof v, name: string, max: number) => (
    <label className={form.field}>
      <span>{name}</span>
      <input className={form.control} maxLength={max} value={v[k]} onChange={(e) => set(k, e.target.value)} />
    </label>
  );
  const notInNotice = !!style?.manufacturingCountry?.length && !style.manufacturingCountry.includes(v.country);

  return (
    <>
      <Link className={styles.back} to={o ? `/purchase-orders/${o.purchaseOrderNo}` : "/purchase-orders"}>{o ? "발주 상세" : "발주 목록"}</Link>
      <h1 className={styles.title}>{o ? `${o.purchaseOrderNo} 고치기` : "발주 작성"}</h1>
      <form onSubmit={(e) => go(e, false)} aria-label="발주">
        <SectionCard title="협력사와 상품">
          <div className={styles.dialogForm}>
            {canSuppliers ? <SelectField label="협력사 (거래 중인 곳만)" value={supplier} onChange={(id) => void pickSupplier(id)} list={list} empty="고르세요" /> : <p className={form.alert}>협력사를 고르려면 협력사 조회 권한이 필요합니다.</p>}
            <label className={form.field}>
              <span>품번</span>
              <input className={form.control} maxLength={30} value={styleNo} onChange={(e) => setStyleNo(e.target.value)} />
            </label>
            <button type="button" className={styles.tool} disabled={!styleNo.trim() || find.isPending} onClick={() => find.mutate(styleNo.trim())}>{find.isPending ? "찾는 중…" : "상품 찾기"}</button>
            {find.error ? <p className={form.alert} role="alert">{errorText(find.error)}</p> : null}
            {style && <p role="status">{style.styleNm} ({style.styleNo}). 고시한 제조국: {style.manufacturingCountry?.length ? style.manufacturingCountry.map((c) => label(COUNTRY, c)).join(", ") : "없음"}</p>}
            <SelectField label="생산 방식" value={v.method} onChange={(x) => set("method", x)} list={PRODUCTION_METHOD} empty="고르세요" />
            <SelectField label="제조국" value={v.country} onChange={(x) => set("country", x)} list={countriesWith([v.country, ...(style?.manufacturingCountry ?? [])])} />
            {notInNotice && <p className={form.notice}>상품 고시의 제조국에 없는 나라입니다. 상품 정보를 먼저 고치지 않으면 발주를 확정할 때 막힙니다.</p>}
            {text("supplierStyleNo", "협력사 품번", 30)}
          </div>
        </SectionCard>
        <SectionCard title="납품과 결제">
          <div className={styles.dialogForm}>
            <label className={form.field}>
              <span>납기</span>
              <input type="date" className={form.control} min={daysAgo(0)} value={v.dueDt} onChange={(e) => set("dueDt", e.target.value)} />
            </label>
            <SelectField label="납품 창고" value={v.warehouse} onChange={(x) => set("warehouse", x)} list={WAREHOUSE} />
            <SelectField label="결제 조건" value={v.term} onChange={(x) => set("term", x)} list={PAYMENT_TERM} empty="고르세요" />
            {text("days", "지급 일수", 3)}
            <SelectField label="통화" value={v.cur} onChange={(x) => setV((p) => ({ ...p, cur: x, inc: x === "KRW" ? "DOMESTIC" : p.inc }))} list={TRADE_CURRENCY} />
            {foreign && <SelectField label="인도 조건" value={v.inc} onChange={(x) => set("inc", x)} list={INCOTERMS} />}
            {style && <SelectField label={foreign ? "생산 계획 (외화 발주는 필수)" : "생산 계획 (있으면)"} value={v.plan} onChange={(x) => set("plan", x)} list={planList} empty={planList.length ? "고르지 않음" : "승인된 계획이 없음"} />}
            {plans.error && <p className={form.alert} role="alert">생산 계획을 읽지 못했습니다. {errorText(plans.error)}</p>}
            {foreign && <p className={form.small}>원화 금액은 저장할 때 확인된 매매기준율로 어림하고, 확정하는 날의 환율로 정해집니다.</p>}
          </div>
        </SectionCard>
        <SectionCard title="수량과 단가">
          {!style ? <p>상품을 찾으면 컬러와 사이즈가 나옵니다.</p> : (
            <>
              <div className={table.wrap} tabIndex={0} role="region" aria-label="발주할 사이즈">
                <table className={table.table}>
                  <thead><tr><th scope="col">컬러 / 사이즈</th><th scope="col">SKU 코드</th><th scope="col">협력사 품목 번호</th><th scope="col">수량</th><th scope="col">단가 ({foreign ? v.cur : "원"})</th></tr></thead>
                  <tbody>
                    {rows.map(({ k, d }) => {
                      const name = `${k.colorNm} ${k.sizeCd}`, on = !!(d.qty.trim() || d.price.trim() || d.item.trim());
                      return (
                        <tr key={k.skuId}>
                          <th scope="row" className={table.nowrap}>{k.colorNm} / {k.sizeCd}</th>
                          <td className={table.nowrap}>{k.skuNo}</td>
                          <td><input className={form.control} maxLength={30} aria-label={`${name} 협력사 품목 번호`} value={d.item} onChange={(e) => setLine(k.skuId, { item: e.target.value })} /></td>
                          <td><input className={form.control} inputMode="numeric" maxLength={9} aria-label={`${name} 수량`} value={d.qty} onChange={(e) => setLine(k.skuId, { qty: e.target.value })} aria-invalid={(on && !QTY.test(d.qty.trim())) || undefined} /></td>
                          <td><input className={form.control} inputMode={foreign ? "decimal" : "numeric"} maxLength={14} aria-label={`${name} 단가`} value={d.price} onChange={(e) => setLine(k.skuId, { price: e.target.value })} aria-invalid={(on && !priceOk(d.price.trim(), v.cur)) || undefined} /></td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
              <p className={form.small}>발주하지 않을 사이즈는 비워 둡니다. {num(used.length)}줄을 적었습니다. 줄 금액과 예정 금액은 저장하면 계산합니다.</p>
            </>
          )}
        </SectionCard>
        <SectionCard title="발주서 조건">
          <div className={styles.dialogForm}>
            <p className={form.small}>작성 중에는 비워 둘 수 있습니다. 발주를 확정하면 발주서가 함께 발급되므로 결재를 올리기 전에 채워야 합니다.{o?.subcontractActAppliedYn === "Y" && " 하도급법이 적용되는 발주라 검사 방법, 지급 방법, 대금 연동도 필요합니다."}</p>
            <OrderTermsFields value={terms} onChange={setTerms} />
            <label className={form.field}>
              <span>발주서 파일{o?.documents[0]?.hasFile ? " (올린 파일이 있습니다. 새로 고르면 바뀝니다)" : ""}</span>
              <input type="file" className={form.control} accept=".pdf,application/pdf" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
            </label>
          </div>
        </SectionCard>
        {save.error ? <p className={form.alert} role="alert">{errorText(save.error)}</p> : null}
        <div className={styles.buttons}>
          <button type="submit" className={styles.reset} disabled={!ok || save.isPending}>{save.isPending ? "처리 중…" : "저장"}</button>
          <button type="button" className={styles.search} disabled={!ok || !hasFile || save.isPending} onClick={(e) => go(e, true)}>저장하고 결재 올리기</button>
        </div>
        {!hasFile && <p className={form.small}>발주서 파일이 있어야 결재를 올릴 수 있습니다.</p>}
      </form>
    </>
  );
}
