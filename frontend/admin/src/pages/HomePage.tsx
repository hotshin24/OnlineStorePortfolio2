import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../lib/session";
import { fetchSummary, type Card } from "../lib/stats";
import { fetchSupplyDeadlines } from "../lib/orders";
import { fetchStallCounts } from "../lib/shipments";
import { num, won } from "../lib/format";
import { MENU_GROUPS } from "../config/menu";
import styles from "./Pages.module.css";

// 관리자 홈 (관리자 01): 인사, 담당 창고, 통계 요약 카드(관리자 17 IM-739 A, 설계 통계 ① 1), 내 메뉴 바로가기.
// 요약 카드는 권한별로 응답에 들어온 것만 보임(매출 = SYS_STAT_SALES, 가입 = SYS_STAT_MEMBER 조회)
const WAREHOUSE: Record<number, string> = { 1: "이천 출고 센터", 2: "부산 보관 센터" };

function StatCards() {
  const { data } = useQuery({ queryKey: ["statSummary"], queryFn: fetchSummary, staleTime: 60_000 });
  if (!data || (!data.sales && !data.members)) return null;
  const card = (title: string, to: string, f: (c: Card) => string, t?: Card, y?: Card) => (
    <li key={title}>
      <Link to={to}>
        <small>{title}</small>
        오늘 {t ? f(t) : "-"}
        <small className={styles.sub}>어제 {y ? f(y) : "-"}</small>
      </Link>
    </li>
  );
  return (
    <section>
      <h2 className={styles.groupTitle}>오늘 요약 ({data.today}, 지금 기준)</h2>
      <ul className={styles.cards}>
        {data.sales && card("순매출", "/stats/sales", (c) => won(c.netSalesAmt), data.sales.today, data.sales.yesterday)}
        {data.sales && card("결제 완료 주문", "/stats/sales", (c) => `${num(c.paidOrderCnt)}건`, data.sales.today, data.sales.yesterday)}
        {data.members && card("신규 가입", "/stats/members", (c) => `${num(c.joinCnt)}명`, data.members.today, data.members.yesterday)}
      </ul>
    </section>
  );
}

/** 공급 기한 카드 (관리자 22 IM-793 A): 주문 조회 권한이 있으면 늘 보임. 탭 건수와 같은 조회를 함께 씀 */
function SupplyCard() {
  const { data } = useQuery({ queryKey: ["supplyDeadlines", "summary"], queryFn: () => fetchSupplyDeadlines(new URLSearchParams({ size: "1" })), staleTime: 60_000 });
  if (!data) return null;
  const none = data.overdueCnt + data.dueTodayCnt === 0;
  return (
    <section>
      <h2 className={styles.groupTitle}>공급 기한 ({data.baseDt} 기준)</h2>
      <ul className={styles.cards}>
        <li>
          <Link to="/orders/supply-deadlines">
            <small>법정 공급 기한 (결제 완료 + 3영업일)</small>
            {none ? "없음" : `기한 지남 ${num(data.overdueCnt)} · 오늘 ${num(data.dueTodayCnt)}`}
            <small className={styles.sub}>다음 영업일 재고 입고 대기 {num(data.upcomingCnt)}</small>
          </Link>
        </li>
      </ul>
    </section>
  );
}

/** 출고 정체 카드 (관리자 24 IM-811 B): 출고 조회 권한이면 보임. 담당 창고만 세고, 누르면 그 조건의 출고 목록 */
function StallCard() {
  const { data } = useQuery({ queryKey: ["shipmentStallCounts"], queryFn: fetchStallCounts, staleTime: 60_000 });
  if (!data) return null;
  return (
    <section>
      <h2 className={styles.groupTitle}>출고 정체 (지금 기준)</h2>
      <ul className={styles.cards}>
        <li>
          <Link to="/shipments?cancelStalled=true&sort=DUE">
            <small>출발 전 취소 확인 지연 (요청 후 {data.cancelStalledHours}시간)</small>
            {data.cancelStalledCnt === 0 ? "없음" : `${num(data.cancelStalledCnt)}건`}
          </Link>
        </li>
        <li>
          <Link to="/shipments?dispatchStalled=true&sort=DUE">
            <small>출발 대기 정체 ({data.dispatchStalledHours}시간)</small>
            {data.dispatchStalledCnt === 0 ? "없음" : `${num(data.dispatchStalledCnt)}건`}
          </Link>
        </li>
      </ul>
    </section>
  );
}

export function HomePage() {
  const { data: me } = useMe();
  if (!me) return null;
  const scopes = me.warehouseScopes.includes(-1) ? "전체 창고" : me.warehouseScopes.map((w) => WAREHOUSE[w] ?? `창고 ${w}`).join(", ");
  return (
    <>
      <h1 className={styles.title}>안녕하세요, {me.adminNm}님</h1>
      <p className={styles.text}>
        담당 창고: <b>{scopes || "없음"}</b>
      </p>
      {can(me, "ORD_ORDER") && <SupplyCard />}
      {can(me, "DLV_SHIPMENT") && <StallCard />}
      {(can(me, "SYS_STAT_SALES") || can(me, "SYS_STAT_MEMBER")) && <StatCards />}
      {MENU_GROUPS.map((g) => {
        const items = g.items.filter((m) => can(me, m.code));
        if (items.length === 0) return null;
        return (
          <section key={g.name}>
            <h2 className={styles.groupTitle}>{g.name}</h2>
            <ul className={styles.cards}>
              {items.map((m) => (
                <li key={m.code}>
                  <Link to={m.path}>
                    <small>{m.code}</small>
                    {m.name}
                  </Link>
                </li>
              ))}
            </ul>
          </section>
        );
      })}
    </>
  );
}
