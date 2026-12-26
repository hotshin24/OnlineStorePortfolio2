import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../lib/session";
import { fetchSummary, type Card } from "../lib/stats";
import { num, won } from "../lib/format";
import { MENU_GROUPS, SHARED_PAGES, shownItems } from "../config/menu";
import { AI_CENTER_NAME, aiNavigation } from "../config/aiMenu";
import { useAgents } from "../lib/ai";
import { useReviewScreens } from "../lib/designReview";
import styles from "./Pages.module.css";
import tabs from "../components/ui/LinkTabs.module.css";
import { HomeTab } from "./home/HomeTab";

// 관리자 홈 (관리자 01, 관리자 29 IM-938~IM-942): [홈] 탭은 오늘 요약(관리자 28 IM-933 A) · 오늘의 할 일 · 현황 + 오른쪽 칸(pages/home/HomeTab),
// [메뉴] 탭(?tab=menu)은 내 메뉴 카드 목록 (IM-942, 사용자 제안).
// 오늘 요약 카드는 그 숫자의 목록으로 감: 결제 완료 주문 → 주문 목록(결제 완료일 오늘, 테스트 계정 제외, IM-934 A·IM-937 B), 신규 가입 → 회원 목록(가입일 오늘), 순매출 → 매출 통계
// 요약 카드는 권한별로 응답에 들어온 것만 보임(매출 = SYS_STAT_SALES, 가입 = SYS_STAT_MEMBER 조회)

function StatCards() {
  const { data } = useQuery({ queryKey: ["statSummary"], queryFn: fetchSummary, staleTime: 60_000 });
  if (!data || (!data.sales && !data.members)) return null;
  const d = data.today;
  const card = (title: string, to: string, go: string, f: (c: Card) => string, t?: Card, y?: Card) => (
    <li key={title}>
      <Link to={to}>
        <small>{title}</small>
        <b className={styles.bigNum}>{t ? f(t) : "-"}</b>
        <small className={styles.sub}>어제 {y ? f(y) : "-"} · {go}</small>
      </Link>
    </li>
  );
  return (
    <section aria-labelledby="today-summary">
      <h2 id="today-summary" className={styles.groupTitle}>오늘 요약 ({d}, 지금 기준)</h2>
      <ul className={styles.cards}>
        {data.sales && card("순매출", "/stats/sales", "매출 통계 보기", (c) => won(c.netSalesAmt), data.sales.today, data.sales.yesterday)}
        {data.sales && card("결제 완료 주문", `/orders?paidFrom=${d}&paidTo=${d}&excludeTest=true`, "주문 목록 보기",
          (c) => `${num(c.paidOrderCnt)}건`, data.sales.today, data.sales.yesterday)}
        {data.members && card("신규 가입", `/members?from=${d}&to=${d}`, "회원 목록 보기", (c) => `${num(c.joinCnt)}명`, data.members.today, data.members.yesterday)}
      </ul>
    </section>
  );
}

export function HomePage() {
  const { data: me } = useMe();
  const [params] = useSearchParams();
  const agents = useAgents();
  const review = useReviewScreens(me).data?.screens.SUMMARY;
  if (!me) return null;
  const menu = params.get("tab") === "menu";
  const { centerPages, operationPages } = aiNavigation(me, agents, !!review && review !== "OFF");
  const tab = (to: string, text: string, on: boolean) => (
    <Link to={to} className={`${tabs.tab} ${on ? tabs.active : ""}`} aria-current={on ? "page" : undefined}>{text}</Link>
  );
  return (
    <>
      <h1 className={styles.title}>안녕하세요, {me.adminNm}님</h1>
      <nav className={tabs.tabs} aria-label="홈 보기">
        {tab("/", "홈", !menu)}
        {tab("/?tab=menu", "메뉴", menu)}
      </nav>
      {!menu && <HomeTab me={me} statCards={(can(me, "SYS_STAT_SALES") || can(me, "SYS_STAT_MEMBER")) ? <StatCards /> : null} />}
      {menu && centerPages.length > 0 && (
        <section>
          <h2 className={styles.groupTitle}>{AI_CENTER_NAME}</h2>
          <ul className={styles.cards}>{centerPages.map(p => <li key={p.path}><Link to={p.path}>{p.label}</Link></li>)}</ul>
        </section>
      )}
      {menu && MENU_GROUPS.map((g) => {
        const items = shownItems(g.items, (c) => can(me, c));
        const shared = SHARED_PAGES.filter((p) => p.group === g.name && p.anyOf.some((m) => can(me, m)));
        const extra = g.name === "운영" ? operationPages : [];
        if (items.length === 0 && shared.length === 0 && extra.length === 0) return null;
        return (
          <section key={g.name}>
            <h2 className={styles.groupTitle}>{g.name}</h2>
            <ul className={styles.cards}>
              {shared.map((p) => (
                <li key={p.path}>
                  <Link to={p.path}>
                    <small>{p.anyOf.join(" · ")}</small>
                    {p.label}
                  </Link>
                </li>
              ))}
              {extra.map(p => <li key={p.path}><Link to={p.path}>{p.label}</Link></li>)}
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
