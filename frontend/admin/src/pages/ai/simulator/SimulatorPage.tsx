import { useState, type FormEvent, type ReactNode } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AiCard } from "../../../components/ai/AiCard";
import { BarChart } from "../../../components/ui/BarChart";
import { SelectField } from "../../../components/ui/DialogParts";
import { KpiGrid, type Kpi } from "../../../components/ui/KpiGrid";
import { Loading } from "../../../components/ui/Loading";
import { SectionCard } from "../../../components/ui/SectionCard";
import type { CodeList } from "../../../config/codes";
import { AGENT } from "../../../lib/ai";
import { errorText } from "../../../lib/errors";
import { dateTime, daysAgo, num, won } from "../../../lib/format";
import { can, useMe } from "../../../lib/session";
import { fetchSimulation, SIM_KEYS, signed, type NewPrice, type Scenario, type Simulation, type SoldOut } from "../../../lib/simulator";
import { StatTabs } from "../../stats/StatTabs";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import table from "../../../components/ui/Table.module.css";
import styles from "./Simulator.module.css";

// 할인 시뮬레이터 (켜기-시뮬 A, AI-206 A, 시뮬레이터-화면 A). 실제 자료와 가정으로 계산한 값을 구역으로 나누고, 계산은 서버가 한다. 가격과 재고를 바꾸지 않는다.
const MAX = 3;
type Pair = { d: string; q: string };
type Applied = { styleNo: string | null; from: string; to: string; s: string; cost: string };

const parse = (s: string | null): Pair[] => {
  const l = (s ?? "").split(",").filter(Boolean).slice(0, MAX).map((x) => { const [d, q] = x.split(":"); return { d: d ?? "", q: q ?? "" }; });
  return l.length ? l : [{ d: "", q: "" }];
};

export function SimulatorPage() {
  const { data: me } = useMe();
  const sales = can(me, "SYS_STAT_SALES"), product = can(me, "SYS_STAT_PRODUCT");
  const targets: CodeList = [...(product ? [["STYLE", "상품 하나"] as const] : []), ...(sales ? [["ALL", "전체"] as const] : [])].map(([a, b]) => [a, b]);
  const [sp, setSp] = useSearchParams();
  const first = () => ({
    target: targets.some(([c]) => c === sp.get("target")) ? sp.get("target")! : (targets[0]?.[0] ?? "ALL"),
    styleNo: sp.get("styleNo") ?? "", from: sp.get("from") ?? daysAgo(28), to: sp.get("to") ?? daysAgo(1), cost: "",
  });
  const [v, setV] = useState(first);
  const [pairs, setPairs] = useState(() => parse(sp.get("s")));
  // 주소에 안까지 들어 있으면(링크, 새로고침) 바로 계산한다
  const [applied, setApplied] = useState<Applied | null>(() => { const f = first(); return sp.get("s") ? { styleNo: f.target === "STYLE" ? f.styleNo : null, from: f.from, to: f.to, s: sp.get("s")!, cost: "" } : null; });
  const s = pairs.map((p) => `${p.d}:${p.q}`).join(",");
  const now: Applied = { styleNo: v.target === "STYLE" ? v.styleNo.trim().toUpperCase() : null, from: v.from, to: v.to, s, cost: v.cost };
  const q = useQuery({
    queryKey: ["simulation", applied], enabled: applied !== null, retry: false, placeholderData: (p) => p,
    queryFn: () => fetchSimulation(applied!, applied!.cost),
  });
  const changed = applied !== null && JSON.stringify(applied) !== JSON.stringify(now);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!changed && applied) return void q.refetch();
    setApplied(now);
    const next = new URLSearchParams();
    const value: Record<(typeof SIM_KEYS)[number], string> = { target: v.target, styleNo: now.styleNo ?? "", from: v.from, to: v.to, s };
    for (const k of SIM_KEYS) if (value[k]) next.set(k, value[k]);
    setSp(next, { replace: true });
  };
  const pair = (i: number, x: Partial<Pair>) => setPairs((l) => l.map((p, n) => (n === i ? { ...p, ...x } : p)));

  return (
    <>
      <div className={page.pageHead}><h1 className={page.title}>할인 시뮬레이터</h1></div>
      <StatTabs />
      <p className={form.small}>가정을 넣어 계산해 봅니다. 예측이 아니며 가격과 재고는 바뀌지 않습니다.</p>
      <form className={page.filters} aria-label="시뮬레이션 조건" onSubmit={submit}>
        <div className={page.filterRow}>
          <SelectField label="대상" value={v.target} onChange={(x) => setV({ ...v, target: x })} list={targets} disabled={targets.length < 2} />
          {v.target === "STYLE" && (
            <label className={form.field}>
              <span>품번</span>
              <input className={form.control} value={v.styleNo} onChange={(e) => setV({ ...v, styleNo: e.target.value })} maxLength={12} pattern="[A-Za-z0-9]{8,12}" title="품번은 영문과 숫자 8~12자입니다." autoComplete="off" required />
            </label>
          )}
          <label className={form.field}>
            <span>실적 기간 (어제까지)</span>
            <span className={page.range}>
              <input type="date" className={form.control} aria-label="실적 시작" value={v.from} max={v.to || daysAgo(1)} onChange={(e) => setV({ ...v, from: e.target.value })} required />
              ~
              <input type="date" className={form.control} aria-label="실적 끝" value={v.to} max={daysAgo(1)} onChange={(e) => setV({ ...v, to: e.target.value })} required />
            </span>
          </label>
          <label className={form.field}>
            <span>원가율 (지금 판매가 대비, %) · 가정</span>
            <input type="number" className={form.control} min={1} max={99} step={1} value={v.cost} onChange={(e) => setV({ ...v, cost: e.target.value })} placeholder="비워도 됩니다" />
          </label>
        </div>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>비교할 안 ({MAX}개까지) · 가정</legend>
          <ol className={styles.scenarios}>
            {pairs.map((p, i) => (
              <li key={i} className={styles.scenario}>
                <b>안 {i + 1}</b>
                <label className={form.field}>
                  <span>할인율 (지금 판매가에서, %)</span>
                  <input type="number" className={form.control} min={0} max={90} step={1} value={p.d} onChange={(e) => pair(i, { d: e.target.value })} required />
                </label>
                <label className={form.field}>
                  <span>주문량 변화 (%)</span>
                  <input type="number" className={form.control} min={-90} max={500} step={1} value={p.q} onChange={(e) => pair(i, { q: e.target.value })} aria-describedby="sim-qty-help" required />
                </label>
                {pairs.length > 1 && <button type="button" className={page.toolSmall} aria-label={`안 ${i + 1} 빼기`} onClick={() => setPairs((l) => l.filter((_, n) => n !== i))}>빼기</button>}
              </li>
            ))}
          </ol>
          <p id="sim-qty-help" className={form.small}>할인하면 얼마나 더 팔릴지는 자료가 없어 직접 넣습니다. 줄어드는 것은 -10처럼 씁니다.</p>
        </fieldset>
        <div className={page.buttons}>
          <button type="button" className={page.toolSmall} disabled={pairs.length >= MAX} onClick={() => setPairs((l) => [...l, { d: "", q: "" }])}>안 더하기</button>
          <button type="submit" className={page.search} disabled={q.isFetching}>{q.isFetching ? "계산 중…" : "계산"}</button>
        </div>
      </form>

      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {q.isLoading && <Loading />}
      <div aria-live="polite" aria-busy={q.isFetching}>
        {q.data && !q.isError && (
          <>
            {changed && <p className={form.notice}>조건이 바뀌었습니다. 다시 계산하세요. 아래는 바꾸기 전 조건의 결과입니다.</p>}
            <div className={`${styles.result} ${changed || q.isPlaceholderData ? styles.stale : ""}`}>
              <Result r={q.data} />
            </div>
          </>
        )}
      </div>
    </>
  );
}

const Title = ({ text, badge }: { text: string; badge: string }) => <span className={styles.head}>{text}<span className={table.badge}>{badge}</span></span>;

function Result({ r }: { r: Simulation }) {
  const a = r.actual, perDay = a.soldQty / r.days;
  const kpis: Kpi[] = [
    { key: "amt", label: "상품 판매가 합계", value: a.productSalesAmt, unit: "원", sub: "할인과 환불을 빼기 전" },
    { key: "qty", label: "판매 수량", value: a.soldQty, unit: "장" },
    { key: "day", label: "하루 평균 판매", value: Math.round(perDay * 10) / 10, unit: "장" },
    ...(a.netSalesAmt !== null ? [{ key: "net", label: "순매출 (참고)", value: a.netSalesAmt, unit: "원" }] : []),
    ...(a.listPriceAmt !== null ? [{ key: "list", label: "정가", value: a.listPriceAmt, unit: "원", sub: a.discountLimitRt === null ? undefined : `할인 한도 ${a.discountLimitRt}%` }] : []),
    ...(a.orderableQty !== null ? [{ key: "stock", label: "일반 주문 가능 재고", value: a.orderableQty, unit: "장" }] : []),
  ];
  const notes = [...(r.base && r.base.priceChangeAmt !== 0 ? [`기간 중 가격이 달라져, 지금 판매가로 다시 곱하면 실제보다 ${signed(r.base.priceChangeAmt)}원입니다.`] : []), ...r.notes];
  return (
    <>
      <SectionCard title={<Title text="실제" badge="실제 자료" />}>
        <KpiGrid label="실제 자료" items={kpis} />
        <p className={form.small}>{r.styleNo ? `${r.styleNo} ${r.styleNm ?? ""}` : "전체 상품"} · {r.from} ~ {r.to} ({r.days}일) · 읽은 시각 {dateTime(r.readAt)}</p>
        {notes.length > 0 && <ul className={`${form.small} ${styles.notes}`}>{notes.map((n) => <li key={n}>{n}</li>)}</ul>}
      </SectionCard>
      {r.base && r.scenarios.length > 0 && <Scenarios r={r} />}
      {r.base && r.sizes.some((x) => x.orderableQty !== null) && <Sizes r={r} />}
      {r.base && (
        <AiCard agentCd={AGENT.SIMULATOR} title="AI 설명" context={{ screenCd: "SIMULATOR", targetNo: `${r.styleNo ? `${r.styleNo}~` : ""}${r.from}~${r.to}` }} examples={questions(r)} />
      )}
    </>
  );
}

/** 가정을 질문에 그대로 적어 보낸다. 모델이 할인율과 주문량을 지어내지 않게 하려는 것 */
function questions(r: Simulation): string[] {
  const one = (s: Scenario) => `할인 ${s.discountRt}%에 주문 ${Math.abs(s.qtyChangeRt)}% ${s.qtyChangeRt < 0 ? "감소" : "증가"}`;
  return [r.scenarios.length > 1 ? `${r.scenarios.map(one).join(", ")}로 가정한 안들을 견줘 주세요.` : `${one(r.scenarios[0])}로 가정한 결과를 설명해 주세요.`];
}

const soldOutText = (x: SoldOut | null) => (x === null ? "-" : `${x.color} / ${x.size}, ${x.soldOutDt ?? "5년 넘게 남음"}`);

function Scenarios({ r }: { r: Simulation }) {
  const base = r.base!, l = r.scenarios;
  const line = (name: string, baseCell: ReactNode, cell: (s: Scenario) => ReactNode) => (
    <tr>
      <th scope="row" className={styles.item}>{name}</th>
      <td className={table.num}>{baseCell}</td>
      {l.map((s, i) => <td key={i} className={table.num}>{cell(s)}</td>)}
    </tr>
  );
  return (
    <SectionCard title={<Title text="안마다 계산한 값" badge="가정으로 계산" />}>
      <div className={table.wrap}>
        <table className={table.table}>
          <caption className={form.srOnly}>안마다 계산한 값</caption>
          <thead><tr><th scope="col">항목</th><th scope="col">지금 가격 기준값</th>{l.map((_, i) => <th key={i} scope="col">안 {i + 1}</th>)}</tr></thead>
          <tbody>
            {line("할인율 (가정)", "-", (s) => `${s.discountRt}%`)}
            {line("주문량 변화 (가정)", "-", (s) => signed(s.qtyChangeRt, "%"))}
            {l[0].prices.length > 0 && line("새 판매가", <Prices l={l[0].prices.map((p) => ({ ...p, newAmt: p.currentAmt, fromListPriceRt: null, overLimit: null, registrable: true }))} />, (s) => <Prices l={s.prices} limit={r.actual.discountLimitRt} />)}
            {line("상품 판매가 합계", won(base.amt), (s) => <b>{won(s.projectedAmt)}</b>)}
            {line("기준값과의 차이", "-", (s) => `${signed(s.diffAmt)}원${s.diffRt === null ? "" : ` (${signed(s.diffRt, "%")})`}`)}
            {line("할인으로 덜 받는 금액", "-", (s) => won(s.discountGivenAmt))}
            {l.some((s) => s.stockLimitedAmt !== null) && line("예상 주문 가운데 지금 재고로 팔 수 있는 금액", "-", (s) => (s.stockLimitedAmt === null ? "-" : won(s.stockLimitedAmt)))}
            {l.some((s) => s.firstSoldOut !== null) && line("가장 먼저 떨어지는 사이즈", "-", (s) => soldOutText(s.firstSoldOut))}
            {line("매출이 그대로이려면 필요한 주문 증가", "-", (s) => `${s.breakEvenRt.toFixed(1)}%${s.breakEvenInRange ? "" : " (넣을 수 있는 범위를 넘음)"}`)}
            {r.costRt !== null && line(`원가를 뺀 금액 (원가율 ${r.costRt}% 가정)`, base.afterCostAmt === null ? "-" : won(base.afterCostAmt), (s) => (s.afterCostAmt === null ? "-" : won(s.afterCostAmt)))}
          </tbody>
        </table>
      </div>
      {r.costRt !== null && <p className={form.small}>원가를 뺀 금액에서 수수료와 택배비는 빼지 않았습니다. 이익이 아닙니다.</p>}
      <BarChart title="안마다 상품 판매가 합계 (가정으로 계산, 원)" format={won} bars={[{ label: "기준값", value: base.amt }, ...l.map((s, i) => ({ label: `안 ${i + 1}`, value: s.projectedAmt }))]} />
    </SectionCard>
  );
}

function Prices({ l, limit }: { l: NewPrice[]; limit?: number | null }) {
  const same = l.every((p) => p.newAmt === l[0].newAmt && p.overLimit === l[0].overLimit) ? l.slice(0, 1) : l;
  return (
    <>
      {same.map((p, i) => (
        <div key={i}>
          {same.length > 1 && `${p.color} `}{won(p.newAmt)}{p.fromListPriceRt !== null && ` (정가 대비 ${p.fromListPriceRt}%)`}
          {p.overLimit && <> <span className={table.badgeStrong}>한도 {limit}% 초과 · 결재 필요</span></>}
          {!p.registrable && <> <span className={table.badge}>10원 단위 아님</span></>}
        </div>
      ))}
    </>
  );
}

function Sizes({ r }: { r: Simulation }) {
  const when = (s: Scenario, skuNo: string, qty: number | null, sold: number) => {
    if (qty === 0) return "재고 없음";
    if (sold === 0) return "판매 없음";
    const x = s.soldOut.find((o) => o.skuNo === skuNo);
    return !x || x.days === null ? "-" : (x.soldOutDt ?? "5년 넘게 남음");
  };
  return (
    <SectionCard title="사이즈마다 재고">
      <div className={table.wrap}>
        <table className={table.table}>
          <caption className={form.srOnly}>사이즈마다 재고와 소진일. 소진일은 가정으로 계산한 값</caption>
          <thead><tr><th scope="col">컬러</th><th scope="col">사이즈</th><th scope="col">기간 판매</th><th scope="col">재고</th>{r.scenarios.map((_, i) => <th key={i} scope="col">안 {i + 1} 소진일 (계산)</th>)}</tr></thead>
          <tbody>
            {r.sizes.map((x) => (
              <tr key={x.skuNo}>
                <td className={table.nowrap}>{x.color}</td><td>{x.size}</td>
                <td className={table.num}>{num(x.soldQty)}</td><td className={table.num}>{x.orderableQty === null ? "-" : num(x.orderableQty)}</td>
                {r.scenarios.map((s, i) => <td key={i} className={table.nowrap}>{when(s, x.skuNo, x.orderableQty, x.soldQty)}</td>)}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </SectionCard>
  );
}
