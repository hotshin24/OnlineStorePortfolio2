import type { ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { fetchDashboard, type Dashboard } from "../../lib/dashboards";
import { errorText } from "../../lib/errors";
import { Loading } from "../../components/ui/Loading";
import page from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import button from "../../components/ui/Button.module.css";
import d from "./Dashboards.module.css";

// 대시보드 공통 틀 (관리자 33, 구현 IM-951~IM-953): 제목 · 기준 시각 · [새로 고침], 오류·불러오는 중, 구역은 children이 그린다.
// 캐시 60초, 창으로 돌아와도 다시 읽지 않고 새로 고침 단추로만.
export function DashboardFrame({ name, title, days, tools, children }: {
  name: string; title: string; days?: number; tools?: ReactNode; children: (d: Dashboard) => ReactNode;
}) {
  const q = useQuery({
    queryKey: ["dashboard", name, days ?? null],
    queryFn: () => fetchDashboard(name, days),
    staleTime: 60_000,
    refetchOnWindowFocus: false,
  });
  return (
    <>
      <div className={d.head}>
        <h1 className={page.title}>{title}</h1>
        {q.data && <span className={d.updated}>기준 {q.data.baseAt.replace("T", " ").slice(0, 16)}</span>}
        <div className={d.headTools}>
          {tools}
          <button type="button" className={`${button.btn} ${button.line} ${button.small}`} onClick={() => q.refetch()} disabled={q.isFetching}>
            {q.isFetching ? "불러오는 중…" : "새로 고침"}
          </button>
        </div>
      </div>
      {q.isLoading && <Loading />}
      {q.error && (
        <p className={form.alert} role="alert">
          {errorText(q.error)}{" "}
          <button type="button" className={form.textLink} onClick={() => q.refetch()}>다시 시도</button>
        </p>
      )}
      {q.data && <div className={`${d.body} ${["stats", "analytics", "orders"].includes(name) ? d.bi : ""}`} aria-busy={q.isFetching}>{children(q.data)}</div>}
    </>
  );
}

/** 구역 카드: h2 제목 + small 기준 + 오른쪽 링크 */
export function Section({ id, title, note, link, children }: { id: string; title: string; note?: string; link?: ReactNode; children: ReactNode }) {
  return (
    <section className={page.card} aria-labelledby={id}>
      <div className={d.secHead}>
        <h2 id={id}>{title}</h2>
        {note && <small>{note}</small>}
        {link && <span className={d.secLink}>{link}</span>}
      </div>
      {children}
    </section>
  );
}
