import { chartValues } from "../../lib/statReadability";
import { StatCoverage } from "./StatCoverage";
import { Fragment, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { LineChart } from "../../components/ui/LineChart";
import { DonutChart } from "../../components/ui/DonutChart";
import { HBarChart } from "../../components/ui/HBarChart";
import { ExcelExportButton } from "../../components/ui/ExcelExport";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { num, shortWon, won } from "../../lib/format";
import { DISCOUNT_KEYS, SALES_SUM_KEYS, byDate, fetchSalesResult, n0, sum, thisMonth, type Row, useStatQuery } from "../../lib/stats";
import { SALES_CHANNEL, label } from "../../config/codes";
import { StatForm } from "./StatForm";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { SortHead, type SortDir } from "../../components/ui/SortHead";
import { StatAiCard } from "./StatAiCard";
import { StatTabs } from "./StatTabs";

// 관리자 17 매출 통계 (설계 통계 ① 2~5, ST-6 A·ST-9 A·ST-14 A, 구현 IM-221 A, 화면 IM-739~IM-743).
// 채널 전체면 날짜마다 합계 1행, 누르면 채널별 행 (IM-740 A). 오늘처럼 집계 전 날짜는 원천에서 바로 센 값(live)
const KEYS = ["from", "to", "channel"];
const discount = (r: Row) => DISCOUNT_KEYS.reduce((a, [k]) => a + n0(r[k]), 0);

function Cells({ r }: { r: Row }) {
  return (
    <>
      <td className={table.num}>{num(n0(r.paidOrderCnt))}</td>
      <td className={table.num}>{won(n0(r.productSalesAmt))}</td>
      <td className={table.num} title={DISCOUNT_KEYS.map(([k, l]) => `${l} ${won(n0(r[k]))}`).join(" · ")}>{won(discount(r))}</td>
      <td className={table.num}>{won(n0(r.deliveryFeeAmt))}</td>
      <td className={table.num} title={`PG ${won(n0(r.pgPaidAmt))} · 예치금 ${won(n0(r.depositUsedAmt))} · 적립금 ${won(n0(r.pointUsedAmt))}`}>{won(n0(r.paidAmt))}</td>
      <td className={table.num}>{won(n0(r.refundTotalAmt))}</td>
      <td className={table.num}><b>{won(n0(r.netSalesAmt))}</b></td>
      <td className={table.num}>{num(n0(r.guestPaidOrderCnt))}</td>
    </>
  );
}

export function SalesStatPage() {
  const defaults = thisMonth();
  const query = useStatQuery(KEYS, defaults);
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["statSales", query.toString()], queryFn: () => fetchSalesResult(query) });
  const [open, setOpen] = useState<Set<string>>(new Set());
  const [dir, setDir] = useState<SortDir>("desc");   // 날짜 표는 최신이 위 (IM-935 B), 막대그래프는 시간 순 그대로
  const rows = q.data?.rows ?? [];
  const days = byDate(rows, "salesDt", SALES_SUM_KEYS);
  const total = sum(rows, SALES_SUM_KEYS);
  const oneChannel = !!query.get("channel");
  const toggle = (d: string) => setOpen((p) => { const n = new Set(p); if (n.has(d)) n.delete(d); else n.add(d); return n; });

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>매출 통계</h1></div>
      <StatTabs />
      <p className={form.small}>결제 완료 일시 기준, 테스트 계정 주문은 뺌. 취소·환불은 환불이 끝난 날 행에 들어갑니다. 지난 날짜는 매일 01:30 집계 값(최근 7일 다시 집계), 오늘은 원천에서 바로 센 값입니다.</p>
      <StatForm keys={KEYS} defaults={defaults} hint="최대 366일" busy={q.isFetching}
        extra={(v, set) => <SelectField label="판매 채널" value={v.channel ?? ""} onChange={(x) => set("channel", x)} list={SALES_CHANNEL} empty="전체" />}
        tools={can(me, "SYS_STAT_SALES", "EXPORT") ? <ExcelExportButton path="/api/admin/stats/sales/export" query={query} /> : null} />
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {q.data && (
        <>
          <p className={styles.sub}>
            {query.get("from")} ~ {query.get("to")} · {oneChannel ? label(SALES_CHANNEL, query.get("channel")) : "채널 전체"} · 순매출 <b>{won(n0(total.netSalesAmt))}</b> · 결제 완료 주문 {num(n0(total.paidOrderCnt))}건
            · 결제 {won(n0(total.paidAmt))} (PG {won(n0(total.pgPaidAmt))}, 예치금 {won(n0(total.depositUsedAmt))}, 적립금 {won(n0(total.pointUsedAmt))})
            · 비회원 {num(n0(total.guestPaidOrderCnt))}건 {won(n0(total.guestNetSalesAmt))}
          </p>
          <StatCoverage coverage={q.data.coverage} />
          {/* 그래프 (관리자 30 IM-946): 일별 금액은 꺾은선, 채널 몫은 원, 할인 출처는 가로 막대. 같은 숫자는 아래 표에 */}
          <LineChart empty="집계 전·자료 없음" title="일별 순매출·결제·환불 (원)" format={won} tick={shortWon} labels={days.map((d) => `${d.date.slice(5)}${d.live || d.date === q.data?.coverage?.liveDate ? " 집계 전" : ""}`)}
            series={[["netSalesAmt", "순매출"], ["paidAmt", "결제 금액"], ["refundTotalAmt", "취소·환불"]].map(([k, n]) => ({ name: n, values: chartValues(days, k, q.data?.coverage?.liveDate) }))} />
          <div className={styles.grid2}>
            {!oneChannel && (
              <DonutChart title="판매 채널별 순매출" format={won} centerFormat={(n) => `${shortWon(n)}원`}
                parts={SALES_CHANNEL.map(([c, n]) => ({ label: n, value: rows.filter((r) => r.salesChannelCd === c).reduce((a, r) => a + n0(r.netSalesAmt), 0) }))} />
            )}
            <HBarChart title="할인 출처별 금액" format={won} bars={DISCOUNT_KEYS.map(([k, l]) => ({ label: l, value: n0(total[k]) }))} />
          </div>
          <StatAiCard title="AI 매출 분석" screenCd="SALES_STAT" from={query.get("from")!} to={query.get("to")!} option={query.get("channel")} optionLabel={oneChannel ? label(SALES_CHANNEL, query.get("channel")) : "채널 전체"}
            examples={["이 기간 매출에서 눈에 띄는 점을 알려 주세요.", ...(oneChannel ? [] : ["어느 채널이 달라졌나요?"])]} />
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr><SortHead label="일자" dir={dir} onToggle={() => setDir(dir === "asc" ? "desc" : "asc")} /><th>채널</th><th>주문</th><th>상품 판매가</th><th>할인</th><th>배송비</th><th>결제</th><th>취소·환불</th><th>순매출</th><th>비회원 주문</th></tr>
              </thead>
              <tbody>
                <tr><th>기간 합계</th><td /><Cells r={total} /></tr>
                {days.length === 0 && <tr><td colSpan={10} className={table.empty}>기간 안에 행이 없습니다.</td></tr>}
                {(dir === "desc" ? [...days].reverse() : days).map((d) => (
                  <Fragment key={d.date}>
                    <tr className={oneChannel ? undefined : table.clickable} onClick={oneChannel ? undefined : () => toggle(d.date)} aria-expanded={oneChannel ? undefined : open.has(d.date)}>
                      <td className={table.nowrap}>{d.date}{d.live && <span className={table.badge}> 집계 전</span>}</td>
                      <td>{oneChannel ? label(SALES_CHANNEL, query.get("channel")) : `전체 ${open.has(d.date) ? "▴" : "▾"}`}</td>
                      <Cells r={d.total} />
                    </tr>
                    {!oneChannel && open.has(d.date) && d.channels.map((c) => (
                      <tr key={String(c.salesChannelCd)}><td /><td className={styles.muted}>{label(SALES_CHANNEL, c.salesChannelCd) || String(c.salesChannelCd)}</td><Cells r={c} /></tr>
                    ))}
                  </Fragment>
                ))}
              </tbody>
            </table>
          </div>
          <p className={form.small}>할인·결제 금액에 마우스를 올리면 할인 5개 항목과 결제 수단별 금액(카드 등 외부 결제·예치금·적립금)을 볼 수 있습니다. 이 화면에서는 유입 경로와 집계 시각을 제공하지 않습니다.</p>
        </>
      )}
    </>
  );
}
