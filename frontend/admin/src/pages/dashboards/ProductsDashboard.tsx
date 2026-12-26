import { useQuery } from "@tanstack/react-query";
import { fetchProductsResult } from "../../lib/stats";
import { Treemap } from "../../components/ui/Treemap";
import { shortWon, won } from "../../lib/format";
import { RatioGauge } from "../../components/ui/RatioGauge";
import { StackBars } from "../../components/ui/StackBars";
import { Link } from "react-router";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { RankTable } from "../../components/ui/RankTable";
import { TodoGrid, type TodoCell } from "../../components/ui/TodoGrid";
import { label, type CodeList } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

/** 시즌 운영 상태 (SEASON_STATUS_CD, 상품 PC-240 A) */
const SEASON_STATUS: CodeList = [["PLANNING", "기획 중"], ["OPERATING", "운영 중"], ["CLOSING", "마감 검토 중"], ["CLOSED", "운영 마감"], ["CANCELED", "기획 취소"]];

// 2. 상품 대시보드 (관리자 33, 참고 이미지 "상품 대시보드"): 상품 현황 · 처리할 일 · 시즌별 상품 · 품절 임박 SKU. 담당 브랜드 범위
export function ProductsDashboard() {
  const { data: me } = useMe();
  return (
    <DashboardFrame name="products" title="상품 대시보드">
      {(data) => {
        const st = sec<Row>(data, "status")!;
        const todo = sec<Row>(data, "todo") ?? {};
        const seasons = rows(data.sections.seasons);
        const low = data.sections.lowStock;
        const go = (q: string) => `/products/styles?${q}`;
        const cells: TodoCell[] = ([
          ["REVIEW_REQUESTED", "새 상품 심사 요청", go("status=REVIEW_REQUESTED")],
          ["MODIFICATION_REQUESTED", "수정 심사 요청", go("status=MODIFICATION_REQUESTED")],
          ["REJECTED", "반려됨", go("status=REJECTED")],
          ["DRAFT", "작성 중", go("status=DRAFT")],
          ["MEDIA_PENDING", "사진 검수 대기", undefined],
          ["PRICE_APPROVAL", "가격 결재 대기 (내가 결재)", "/products/price-changes?waitingForMe=true"],
          ["PRICE_SCHEDULED", "7일 안 반영될 가격", "/products/price-changes"],
        ] as [string, string, string | undefined][]).filter(([k]) => k in todo).map(([key, lb, to]) => ({ key, label: lb, count: n(todo[key]), to }));
        return (
          <>
            <Section id="prd-status" title="상품 현황" note="담당 브랜드 범위" link={<Link to="/products/styles">상품 목록 ›</Link>}>
              <div className={d.productStatus}><KpiGrid showTable={false} colored label="상품 현황" items={[
                { key: "all", label: "전체 등록", value: n(st.ALL), unit: "개", to: "/products/styles" },
                { key: "on", label: "판매 중", value: n(st.ON_SALE), unit: "개", to: go("saleStatus=ON_SALE") },
                { key: "ready", label: "판매 예정", value: n(st.READY), unit: "개", to: go("saleStatus=READY") },
                { key: "susp", label: "판매 중지", value: n(st.SUSPENDED), unit: "개", to: go("saleStatus=SUSPENDED") },
                { key: "disc", label: "단종", value: n(st.DISCONTINUED), unit: "개", to: go("saleStatus=DISCONTINUED") },
                { key: "sold", label: "품절 SKU", value: n(st.SOLD_OUT_SKU), unit: "개", sub: `판매 중 SKU ${num(n(st.ON_SALE_SKU))}개 중 · 두 창고 합계 0`,
                  help: "판매 중 상품의 SKU 중 두 창고 일반 주문 가능 수량 합계가 0", to: can(me, "INV_STOCK") ? "/stocks?soldOut=true&saleStatus=ON_SALE" : undefined },
              ]} /></div>
            </Section>
            <div className={`${d.insights} ${d.filledInsights}`}>
              <CategoryMap today={data.baseAt.slice(0,10)} baseAt={data.baseAt} allowed={can(me, "SYS_STAT_PRODUCT")} />
              <Section id="prd-ratio" title="품절 비율" note="판매 중 SKU · 두 창고 주문 가능 합계 0">
                <RatioGauge used={n(st.SOLD_OUT_SKU)} limit={n(st.ON_SALE_SKU)} label="품절 SKU 비율" description={`${num(n(st.SOLD_OUT_SKU))} / ${num(n(st.ON_SALE_SKU))}개`} />
                <dl className={d.snapshotFacts}>
                  <div><dt>품절 SKU</dt><dd>{num(n(st.SOLD_OUT_SKU))}개</dd></div>
                  <div><dt>판매 중 SKU</dt><dd>{num(n(st.ON_SALE_SKU))}개</dd></div>
                </dl>
                <p className={d.cellSub}>상품 수와 SKU 수는 다릅니다. 품절은 판매 중 상품의 SKU 중 두 창고 일반 주문 가능 수량 합계가 0인 경우입니다.</p>
              </Section>
            </div>
            <Section id="prd-todo" title="처리할 일" note="지금 남은 건">
              <TodoGrid label="상품 처리할 일 · 반려와 검수 우선" cells={[...cells].sort((a, b) => ["REJECTED", "MODIFICATION_REQUESTED", "REVIEW_REQUESTED", "MEDIA_PENDING", "PRICE_APPROVAL", "PRICE_SCHEDULED", "DRAFT"].indexOf(a.key) - ["REJECTED", "MODIFICATION_REQUESTED", "REVIEW_REQUESTED", "MEDIA_PENDING", "PRICE_APPROVAL", "PRICE_SCHEDULED", "DRAFT"].indexOf(b.key))} />
            </Section>
            <div className={d.two}>
              <Section id="prd-season" title="시즌별 상품" note="최근 시즌 8개">
                <div className={d.stack}>
                  <StackBars label="시즌별 판매 상태 비교" unit="개" empty="시즌 자료 없음" bars={[...seasons].reverse().map((s) => ({ key: String(s.seasonId), name: String(s.seasonCd), parts: [{ name: "판매 중", value: n(s.onSale) }, { name: "판매 예정", value: n(s.ready) }, { name: "중지·단종", value: n(s.stopped) }] }))} />
                  <details><summary>표로 보기</summary><div className={table.wrap}>
                    <table className={table.table}>
                      <thead>
                        <tr><th>시즌</th><th>운영 상태</th><th className={table.num}>판매 중</th><th className={table.num}>판매 예정</th>
                          <th className={table.num}>중지·단종</th><th className={table.num}>합계</th></tr>
                      </thead>
                      <tbody>
                        {seasons.length === 0 && <tr><td colSpan={6} className={table.empty}>담당 범위에 상품이 없습니다.</td></tr>}
                        {seasons.map((s) => (
                          <tr key={String(s.seasonId)}>
                            <td className={table.nowrap}><Link to={go(`seasonId=${s.seasonId}`)}>{String(s.seasonCd)}</Link> <span className={d.cellSub}>{String(s.seasonNm ?? "")}</span></td>
                            <td className={table.nowrap}>{label(SEASON_STATUS, s.seasonStatusCd)}</td>
                            <td className={table.num}>{num(n(s.onSale))}</td><td className={table.num}>{num(n(s.ready))}</td>
                            <td className={table.num}>{num(n(s.stopped))}</td><td className={table.num}>{num(n(s.total))}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div></details>
                </div>
              </Section>
              {low !== undefined && (
                <Section id="prd-low" title="품절 임박 SKU" note="판매 중 · 두 창고 일반 주문 가능 1~5개 · 수량 / 임박 기준 5개">
                  <RankTable label="품절 임박 SKU" valueLabel="주문 가능" format={(v) => `${num(v)} / 5개`} empty="품절 임박 SKU가 없습니다." max={5} showBars={false}
                    rows={rows(low).map((r, i) => ({ key: `${r.styleId}-${i}`, name: String(r.styleNm), sub: `${r.colorNm} / ${r.sizeCd}`,
                      to: `/products/styles/${r.styleId}`, value: n(r.orderableQty) }))} />
                  <p className={d.moreLink}><Link to="/stocks?saleStatus=ON_SALE&sort=ORDERABLE">재고 목록에서 보기 ›</Link></p>
                </Section>
              )}
            </div>
          </>
        );
      }}
    </DashboardFrame>
  );
}

/** 기존 상품 통계의 분류별 순판매 금액. 재고 수량이나 상품 등록 수와 섞지 않는다. */
function CategoryMap({ today, baseAt, allowed }: { today: string; baseAt: string; allowed: boolean }) {
  const from = `${today.slice(0,8)}01`;
  const q = useQuery({ queryKey:["productDashboardCategories",from,today,baseAt], enabled:allowed,
    queryFn:() => fetchProductsResult(new URLSearchParams({from,to:today,groupBy:"CATEGORY",limit:"500"})),
    staleTime:60_000, refetchOnWindowFocus:false });
  const list = q.data?.rows ?? [], hidden = list.filter(r => typeof r.netAmt !== "number" || r.netAmt <= 0).length;
  return <Section id="prd-category" title="상품 분류별 판매 트리맵" note={`${from}~${today} · 순판매 금액 · 등록 상품 수가 아님`}>
    {!allowed ? <p>상품 판매 통계 조회 권한이 필요합니다.</p> : q.isPending ? <p>분류별 판매 자료를 불러오는 중입니다.</p> : q.isError ? <p role="alert">분류별 판매 자료를 읽지 못했습니다. <button type="button" onClick={() => q.refetch()}>다시 시도</button></p> : <>
      <Treemap showTable={false} label="관리 분류별 순판매 금액" format={(value) => `${shortWon(value)}원`} items={list.filter(r=>typeof r.netAmt === "number" && r.netAmt>0).map(r=>({key:String(r.keyId),label:String(r.keyNm),value:r.netAmt as number}))} />
      <p className={d.cellSub}>상품 통계 조회 범위의 판매 금액입니다. 위 담당 브랜드의 등록 상품 수와 기준이 다릅니다. 할인 전 금액에서 취소·반품을 뺀 기존 상품 판매 집계입니다. 오늘은 진행 중이며 원장 대조 전입니다. 0 이하 또는 미집계 {hidden}개는 표에만 표시합니다.{list.length >= 500 && " 최대 500개 분류입니다."}</p>
      {!!q.data?.coverage?.missingDates.length && <p>일 집계가 없는 날짜 {q.data.coverage.missingDates.length}일이 있습니다.</p>}
      <details><summary>표로 보기</summary><div className={table.wrap}><table className={table.table}><thead><tr><th>분류</th><th>순판매 금액</th></tr></thead><tbody>{list.map(r=><tr key={String(r.keyId)}><td>{String(r.keyNm)}</td><td>{typeof r.netAmt === "number" ? won(r.netAmt) : "미집계"}</td></tr>)}</tbody></table></div></details>
    </>}
  </Section>;
}
