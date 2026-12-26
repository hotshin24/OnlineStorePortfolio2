import { StageBars } from "../../components/ui/StageBars";
import { Link } from "react-router";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { BarChart } from "../../components/ui/BarChart";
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
              <KpiGrid colored label="상품 현황" items={[
                { key: "all", label: "전체 등록", value: n(st.ALL), unit: "개", to: "/products/styles" },
                { key: "on", label: "판매 중", value: n(st.ON_SALE), unit: "개", to: go("saleStatus=ON_SALE") },
                { key: "ready", label: "판매 예정", value: n(st.READY), unit: "개", to: go("saleStatus=READY") },
                { key: "susp", label: "판매 중지", value: n(st.SUSPENDED), unit: "개", to: go("saleStatus=SUSPENDED") },
                { key: "disc", label: "단종", value: n(st.DISCONTINUED), unit: "개", to: go("saleStatus=DISCONTINUED") },
                { key: "sold", label: "품절 SKU", value: n(st.SOLD_OUT_SKU), unit: "개", sub: `판매 중 SKU ${num(n(st.ON_SALE_SKU))}개 중 · 두 창고 합계 0`,
                  help: "판매 중 상품의 SKU 중 두 창고 일반 주문 가능 수량 합계가 0", to: can(me, "INV_STOCK") ? "/stocks?soldOut=true&saleStatus=ON_SALE" : undefined },
              ]} />
            </Section>
            <Section id="prd-todo" title="처리할 일" note="지금 남은 건">
              <StageBars label="상품 등록 단계" unit="개" stages={cells.filter((c) => ["DRAFT", "REVIEW_REQUESTED", "MODIFICATION_REQUESTED", "REJECTED"].includes(c.key)).map((c) => ({ key: c.key, name: c.label, count: c.count, to: c.to }))} />
              <TodoGrid label="상품 처리할 일" cells={cells} />
            </Section>
            <div className={d.two}>
              <Section id="prd-season" title="시즌별 상품" note="최근 시즌 8개">
                <div className={d.stack}>
                  <BarChart title="시즌별 판매 중 상품 수" format={(v) => `${num(v)}개`}
                    bars={[...seasons].reverse().map((s) => ({ label: String(s.seasonCd), value: n(s.onSale) }))} />
                  <div className={table.wrap}>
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
                  </div>
                </div>
              </Section>
              {low !== undefined && (
                <Section id="prd-low" title="품절 임박 SKU" note="판매 중 · 두 창고 일반 주문 가능 1~5개 · 막대는 5개 기준">
                  <RankTable label="품절 임박 SKU" valueLabel="주문 가능" format={(v) => `${num(v)}개`} empty="품절 임박 SKU가 없습니다." max={5}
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
