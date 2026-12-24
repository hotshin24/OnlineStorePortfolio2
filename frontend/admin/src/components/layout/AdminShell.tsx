import { Fragment, useCallback, useRef, useState } from "react";
import { Link, Navigate, Outlet, useLocation } from "react-router";
import { useQueryClient } from "@tanstack/react-query";
import { adminCall } from "../../lib/api";
import { SIGNED_IN } from "../../lib/queryClient";
import { can, useMe } from "../../lib/session";
import { DASHBOARDS, MENU_GROUPS, menuActive, RETURNS_PAGE } from "../../config/menu";
import styles from "./AdminShell.module.css";
import { Loading } from "../ui/Loading";
import { AiPanel } from "../ai/AiPanel";
import { AGENT, useAgents } from "../../lib/ai";
import { AI_MENU } from "../../lib/aiAdmin";
import { clearAiStorage } from "../../lib/aiRun";

// 관리자 공통 틀 (관리자 01, 구현 IM-540 A): 위쪽 이름·로그아웃, 왼쪽 메뉴 그룹 6개(펼치기·접기),
// 메뉴는 권한 "메뉴:READ"이 있을 때만 보인다. /me를 읽기 전에는 틀을 그리지 않고, 401·2차 인증 전이면 lib/queryClient가 로그인 쪽으로 보낸다.
export function AdminShell() {
  const { data: me, isPending, isError } = useMe();
  const location = useLocation();
  const qc = useQueryClient();
  const [closed, setClosed] = useState<Record<string, boolean>>({});
  const [menuOpen, setMenuOpen] = useState(false);
  const agents = useAgents();
  const [aiOpen, setAiOpen] = useState(false);
  const aiButton = useRef<HTMLButtonElement>(null);
  const closeAi = useCallback(() => setAiOpen(false), []);

  if (isPending) return <Loading />;
  if (isError || !me) return <p className={styles.loading}>로그인 정보를 확인하지 못했습니다.</p>;
  if (me.stage !== "ACTIVE") return <Navigate to={`/login?next=${encodeURIComponent(location.pathname)}`} replace />;

  async function logout() {
    try {
      await adminCall("/api/admin/auth/logout", { method: "POST" });
    } finally {
      sessionStorage.removeItem(SIGNED_IN);
      clearAiStorage();
      qc.clear();   // 다른 관리자가 같은 창으로 로그인할 때 앞사람 데이터가 남지 않게
      window.location.assign("/login?reason=logout");
    }
  }

  // 반품 (관리자 35 IM-958 A): 주문 목록 바로 아래, 주문 조회가 없는 물류 담당은 그룹 맨 아래
  const showReturns = RETURNS_PAGE.anyOf.some((m) => can(me, m));
  const returnsLink = (
    <li>
      <Link to={RETURNS_PAGE.path} className={location.pathname === RETURNS_PAGE.path ? styles.active : undefined}
        aria-current={location.pathname === RETURNS_PAGE.path ? "page" : undefined} onClick={() => setMenuOpen(false)}>
        {RETURNS_PAGE.label}
      </Link>
    </li>
  );

  // AI 쪽: 메뉴 하나(SYS_AI)에 화면이 셋이고, 설계 문서는 도우미 목록에 있을 때만 보여 MENUS에 넣지 않는다
  const aiPages: { path: string; label: string; also?: string }[] = [
    ...(agents.some((a) => a.agentCd === AGENT.DESIGN_DOC) ? [{ path: "/ai/docs", label: "설계 문서 도우미" }] : []),
    ...(can(me, AI_MENU) ? [{ path: "/ai/usage", label: "AI 사용량·시험", also: "/ai/test-runs" }] : []),
  ];

  // 그룹 맨 위 대시보드 (관리자 33): 그 대시보드 메뉴 READ 중 하나라도 있으면
  const groups = MENU_GROUPS.map((g) => ({
    ...g,
    dashboards: (DASHBOARDS[g.name] ?? []).filter((d) => d.anyOf.some((m) => can(me, m))),
    items: g.items.filter((m) => can(me, m.code)),
  })).filter((g) => (g.name === "운영" && aiPages.length > 0) || g.items.length > 0 || g.dashboards.length > 0 || (g.name === RETURNS_PAGE.group && showReturns));

  return (
    <div className={`${styles.shell} ${aiOpen ? styles.withAi : ""}`}>
      <header className={styles.top}>
        <button type="button" className={styles.menuButton} aria-expanded={menuOpen} aria-controls="admin-nav" onClick={() => setMenuOpen(!menuOpen)}>
          메뉴
        </button>
        <Link to="/" className={styles.brand}>
          MONOWAVE <span>관리자</span>
        </Link>
        <span className={styles.who}>
          {me.adminNm} <span>({me.loginId})</span>
        </span>
        {agents.length > 0 && (
          <button ref={aiButton} type="button" className={styles.aiButton} aria-label="AI 도우미" aria-expanded={aiOpen} aria-controls="ai-panel" onClick={() => setAiOpen(!aiOpen)}>
            AI<span className={styles.wideOnly}> 도우미</span>
          </button>
        )}
        <button type="button" className={styles.logout} onClick={logout}>
          로그아웃
        </button>
      </header>
      <nav id="admin-nav" className={`${styles.side} ${menuOpen ? styles.sideOpen : ""}`} aria-label="관리자 메뉴">
        {groups.map((g) => {
          const isClosed = !!closed[g.name];
          return (
            <section key={g.name} className={styles.group}>
              <h2>
                <button type="button" aria-expanded={!isClosed} onClick={() => setClosed((c) => ({ ...c, [g.name]: !isClosed }))}>
                  {g.name}
                </button>
              </h2>
              {!isClosed && (
                <ul>
                  {g.dashboards.map((d) => (
                    <li key={d.name}>
                      <Link
                        to={d.path}
                        className={location.pathname === d.path ? styles.active : undefined}
                        aria-current={location.pathname === d.path ? "page" : undefined}
                        onClick={() => setMenuOpen(false)}
                      >
                        {d.label}
                      </Link>
                    </li>
                  ))}
                  {g.name === "운영" && aiPages.map((p) => {
                    const on = location.pathname === p.path || (p.also && location.pathname.startsWith(p.also));
                    return <li key={p.path}><Link to={p.path} className={on ? styles.active : undefined} aria-current={on ? "page" : undefined} onClick={() => setMenuOpen(false)}>{p.label}</Link></li>;
                  })}
                  {g.items.map((m) => (
                    <Fragment key={m.code}>
                    <li>
                      <Link
                        to={m.path}
                        className={menuActive(m, location.pathname) ? styles.active : undefined}
                        aria-current={menuActive(m, location.pathname) ? "page" : undefined}
                        onClick={() => setMenuOpen(false)}
                      >
                        {m.name}
                      </Link>
                    </li>
                    {m.code === RETURNS_PAGE.after && showReturns && returnsLink}
                    </Fragment>
                  ))}
                  {g.name === RETURNS_PAGE.group && showReturns && !g.items.some((m) => m.code === RETURNS_PAGE.after) && returnsLink}
                </ul>
              )}
            </section>
          );
        })}
        {groups.length === 0 && <p className={styles.empty}>쓸 수 있는 메뉴가 없습니다. 계정·권한 관리자에게 역할을 요청하세요.</p>}
      </nav>
      <main className={styles.content}>
        <Outlet />
      </main>
      {aiOpen && agents.length > 0 && <AiPanel agents={agents} opener={aiButton} onClose={closeAi} />}
    </div>
  );
}
