import { useState, type FormEvent } from "react";
import { Link, useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SectionCard } from "../../components/ui/SectionCard";
import { LoadingRow } from "../../components/ui/Loading";
import { errorText } from "../../lib/errors";
import { date, nowLocal, num } from "../../lib/format";
import { createShipment, draftOf, fetchImportOptions, toTransport, transportProblem, useImportAction, type ShipmentDetail } from "../../lib/importing";
import { can, useMe } from "../../lib/session";
import { Forbidden } from "../MenuPage";
import { TransportFields } from "./TransportFields";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 선적 등록 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-8). 배가 떠난 뒤에 적는다. FOB·CIF는 이때 매입이 정해진다
const POS = /^[1-9]\d{0,8}$/;

export function CargoShipmentNewPage() {
  const { data: me } = useMe();
  const navigate = useNavigate();
  const [v, setV] = useState(() => draftOf()), [order, setOrder] = useState(""), [find, setFind] = useState(""), [qty, setQty] = useState<Record<number, string>>({});
  const opt = useQuery({ queryKey: ["importOptions", ""], queryFn: () => fetchImportOptions() });
  const m = useImportAction((b: Parameters<typeof createShipment>[0]) => createShipment(b), (s: ShipmentDetail) => navigate(`/cargo-shipments/${s.cargoShipmentId}`, { replace: true }));
  if (!can(me, "SCM_IMPORT_COST", "WRITE")) return <Forbidden />;
  const plans = opt.data?.plans ?? [], picked = plans.filter((p) => qty[p.inboundPlanId]), shown = plans.filter((p) => !find || p.purchaseOrderNo.includes(find) || qty[p.inboundPlanId]);
  const currencies = [...new Set(picked.map((p) => p.currencyCd))];
  const bad = picked.find((p) => !POS.test(qty[p.inboundPlanId]) || Number(qty[p.inboundPlanId]) > p.plannedQty - p.shippedQty);
  const problem = transportProblem(v, nowLocal()) || (currencies.length > 1 ? `통화가 다른 발주(${currencies.join(", ")})는 선적을 나눠 등록해 주세요.` : bad ? `${bad.skuNo}의 수량은 1~${num(bad.plannedQty - bad.shippedQty)}입니다.` : null);
  const ok = transportProblem(v, nowLocal()) === null && !problem && picked.length > 0;
  const submit = (e: FormEvent) => { e.preventDefault(); if (ok && !m.isPending) m.mutate({ ...toTransport(v), items: picked.map((p) => ({ inboundPlanId: p.inboundPlanId, shippedQty: Number(qty[p.inboundPlanId]) })) }); };
  return (
    <>
      <Link className={styles.back} to="/cargo-shipments">선적 목록</Link>
      <h1 className={styles.title}>선적 등록</h1>
      <p className={form.small}>배나 비행기가 떠난 뒤에 적습니다. FOB와 CIF 발주는 여기 적은 수량과 출항일로 협력사 매입이 정해지고, 줄을 지울 수 없습니다. 틀리면 정정합니다.</p>
      {opt.error && <p className={form.alert} role="alert">실을 상품을 읽지 못했습니다. {errorText(opt.error)}</p>}
      <SectionCard title="실은 상품">
        <form className={styles.buttons} aria-label="발주로 거르기" onSubmit={(e) => { e.preventDefault(); setFind(order.trim()); }}>
          <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={20} value={order} onChange={(e) => setOrder(e.target.value)} /></label>
          <button type="submit" className={styles.tool}>거르기</button>
        </form>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="실을 수 있는 상품">
          <table className={table.table}>
            <thead><tr><th scope="col">발주</th><th scope="col">상품</th><th scope="col">입고 예정일</th><th scope="col" className={table.num}>예정</th><th scope="col" className={table.num}>이미 실음</th><th scope="col">이번 수량</th></tr></thead>
            <tbody>
              {opt.isLoading ? <LoadingRow cols={6} /> : shown.length === 0 ? <tr><td colSpan={6} className={table.empty}>실을 수 있는 상품이 없습니다. 확정한 해외 발주만 보입니다.</td></tr> : shown.map((p) => (
                <tr key={p.inboundPlanId}>
                  <td className={table.nowrap}>{p.purchaseOrderNo}<br /><span className={styles.muted}>{p.supplierNm}, {p.incotermsCd}, {p.currencyCd}</span></td><td>{p.styleNm}<br /><span className={styles.muted}>{p.colorNm} / {p.sizeCd} · {p.skuNo}</span></td><td className={table.nowrap}>{date(p.plannedDt)}</td><td className={table.num}>{num(p.plannedQty)}</td><td className={table.num}>{num(p.shippedQty)}</td>
                  <td><input className={form.control} inputMode="numeric" maxLength={9} aria-label={`${p.skuNo} 이번 수량`} value={qty[p.inboundPlanId] ?? ""} onChange={(e) => setQty((o) => ({ ...o, [p.inboundPlanId]: e.target.value }))} /></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {picked.length > 0 && !bad && <p role="status">{num(picked.length)}줄, {num(picked.reduce((n, p) => n + Number(qty[p.inboundPlanId]), 0))}개</p>}
      </SectionCard>
      <SectionCard title="운송">
        <form className={styles.dialogForm} aria-label="선적 등록" onSubmit={submit}>
          <TransportFields v={v} onChange={setV} vendors={opt.data?.vendors ?? []} />
          {problem && <p className={form.alert} role="alert">{problem}</p>}
          {m.error != null && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
          <div className={styles.buttons}><button type="submit" className={styles.search} disabled={!ok || m.isPending}>{m.isPending ? "저장 중…" : "등록"}</button></div>
        </form>
      </SectionCard>
    </>
  );
}
