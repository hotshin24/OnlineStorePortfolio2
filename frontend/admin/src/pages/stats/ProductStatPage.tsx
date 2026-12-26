import { ScrollTable } from "../../components/ui/ScrollTable";
import { StatCoverage } from "./StatCoverage";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { ExcelExportButton } from "../../components/ui/ExcelExport";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { num, won, shortWon } from "../../lib/format";
import { fetchProductsResult, n0, useStatQuery } from "../../lib/stats";
import { label, type CodeList } from "../../config/codes";
import { StatAiCard } from "./StatAiCard";
import { StatForm } from "./StatForm";
import { StatTabs } from "./StatTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { HBarChart } from "../../components/ui/HBarChart";
import { DonutChart } from "../../components/ui/DonutChart";

// 관리자 17 상품 판매 순위 (설계 통계 ② 8, 상품 PC-334~PC-338, 구현 IM-221 A, 화면 IM-742 A). 판매 금액은 할인 전 판매가 × 수량
const KEYS = ["from", "to", "groupBy", "limit"];
const GROUP_BY: CodeList = [["STYLE", "스타일"], ["SKU", "SKU"], ["CATEGORY", "관리 분류"], ["BRAND", "브랜드"]];
const LIMITS: CodeList = [["20", "20개"], ["50", "50개"], ["100", "100개"], ["500", "500개"]];

function last30(): { from: string; to: string } {
  const t = new Date();
  const f = new Date(t.getTime() - 29 * 86400000);
  const s = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  return { from: s(f), to: s(t) };
}

export function ProductStatPage() {
  const defaults = { ...last30(), groupBy: "STYLE", limit: "50" };
  const query = useStatQuery(KEYS, defaults);
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["statProducts", query.toString()], queryFn: () => fetchProductsResult(query) });
  const g = query.get("groupBy") ?? "STYLE";
  const rows = q.data?.rows ?? [];

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>상품 판매 통계</h1></div>
      <StatTabs />
      <p className={form.small}>결제 완료 일자 기준, 판매 금액은 할인 전 판매가 × 수량. 관리 분류·브랜드는 지금 기준으로 묶습니다. 재고는 재고 화면에서 봅니다.</p>
      <StatForm keys={KEYS} defaults={defaults} hint="최대 92일, 기본 최근 30일" busy={q.isFetching}
        extra={(v, set) => (
          <>
            <SelectField label="묶음 기준" value={v.groupBy ?? "STYLE"} onChange={(x) => set("groupBy", x)} list={GROUP_BY} />
            <SelectField label="행 수" value={v.limit ?? "50"} onChange={(x) => set("limit", x)} list={LIMITS} />
          </>
        )}
        tools={can(me, "SYS_STAT_PRODUCT", "EXPORT") ? <ExcelExportButton path="/api/admin/stats/products/export" query={query} /> : null} />
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {q.data && (
        <>
          <p className={styles.sub}>{query.get("from")} ~ {query.get("to")} · {label(GROUP_BY, g)} 기준 · 주문 금액 내림차순 {num(rows.length)}행 (취소·반품 차감 전, 동액이면 주문 수량 내림차순 → 코드 ID 오름차순)</p>
          <StatCoverage coverage={q.data.coverage} />
          {/* 그래프 (관리자 30 IM-946): 순위는 가로 막대 위 10개, 몫은 원(위 5개 + 기타, 받은 행 안에서) */}
          {/* 몫(원)은 묶음이 적은 관리 분류·브랜드일 때만: 스타일·SKU는 위 5개 몫이 몇 %라 "기타"만 커짐 */}
          <div className={g === "CATEGORY" || g === "BRAND" ? styles.grid2 : undefined}>
            <HBarChart title="주문 금액 상위 10개 (취소·반품 차감 전)" format={won} bars={rows.slice(0, 10).map((r) => ({ label: g === "CATEGORY" || g === "BRAND" ? String(r.keyNm ?? r.keyCd ?? "-") : `${String(r.keyCd ?? "")} ${String(r.keyNm ?? "")}`.trim(), value: n0(r.orderAmt) }))} />
            {(g === "CATEGORY" || g === "BRAND") && (
              <DonutChart title={`순판매 금액 몫 (받은 ${num(rows.length)}행 안에서)`} format={won} centerFormat={(n) => `${shortWon(n)}원`}
                parts={rows.map((r) => ({ label: String(r.keyNm ?? r.keyCd ?? "-"), value: n0(r.netAmt) }))} />
            )}
          </div>
          <StatAiCard title="AI 상품 판매 분석" screenCd="PRODUCT_STAT" from={query.get("from")!} to={query.get("to")!} option={g} optionLabel={`${label(GROUP_BY, g)} 기준`} examples={["앞 기간보다 많이 달라진 상품을 알려 주세요."]} />
          <ScrollTable label="상품 판매 통계 전체 열">
            <table className={table.table}>
              <thead><tr><th>주문 금액 순위</th><th>코드</th><th>이름</th><th>주문 수량</th><th>주문 금액</th><th>취소 수량</th><th>취소 금액</th><th>반품 수량</th><th>반품 금액</th><th>순수량</th><th>순금액</th></tr></thead>
              <tbody>
                {rows.length === 0 && <tr><td colSpan={11} className={table.empty}>기간 안에 판매가 없습니다.</td></tr>}
                {rows.map((r) => (
                  <tr key={String(r.keyId)}>
                    <td>{String(r.rank)}</td>
                    <td>{g === "STYLE" && can(me, "PRD_STYLE") ? <Link to={`/products/styles/${String(r.keyId)}`}>{String(r.keyCd)}</Link> : String(r.keyCd ?? "-")}</td>
                    <td className={table.nowrap}>{String(r.keyNm ?? "-")}</td>
                    <td className={table.num}>{num(n0(r.orderQty))}</td>
                    <td className={table.num}>{won(n0(r.orderAmt))}</td>
                    <td className={table.num}>{num(n0(r.canceledQty))}</td>
                    <td className={table.num}>{won(n0(r.canceledAmt))}</td>
                    <td className={table.num}>{num(n0(r.returnedQty))}</td>
                    <td className={table.num}>{won(n0(r.returnedAmt))}</td>
                    <td className={table.num}>{num(n0(r.netQty))}</td>
                    <td className={table.num}><b>{won(n0(r.netAmt))}</b></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </ScrollTable>
        </>
      )}
    </>
  );
}
