import { aiNavigation, type AiPage } from "../../config/aiMenu";
import { ADMIN_SESSION_SIGNAL, notifyAdminSessionChanged } from "../../lib/adminTabs";
import { LoginPage } from "../../pages/LoginPage";
import { ME_KEY, fetchMe, type Me } from "../../lib/session";
import { Fragment, useCallback, useEffect, useRef, useState } from "react";
import { Link, Navigate, Outlet, useLocation } from "react-router";
import { useQueryClient } from "@tanstack/react-query";
import { adminCall } from "../../lib/api";
import { SIGNED_IN } from "../../lib/queryClient";
import { can, serverDown, useMe } from "../../lib/session";
import { DASHBOARDS, MENU_GROUPS, menuActive, SHARED_PAGES, shownItems } from "../../config/menu";
import styles from "./AdminShell.module.css";
import { useTabTitle } from "./useTabTitle";
import { Loading } from "../ui/Loading";
import { StatePage } from "../ui/StatePage";
import state from "../ui/StatePage.module.css";
import { AiPanel } from "../ai/AiPanel";
import { AGENT, hasChat, useAgents } from "../../lib/ai";
import { useReviewScreens } from "../../lib/designReview";
import { clearAiStorage } from "../../lib/aiRun";

// 관리자 공통 틀 (관리자 01, 구현 IM-540 A): 위쪽 이름·로그아웃, 업무 메뉴 그룹과 맨 위 AI Control Center(펼치기·접기),
// 메뉴는 권한 "메뉴:READ"이 있을 때만 보인다. /me를 읽기 전에는 틀을 그리지 않고, 401·2차 인증 전이면 lib/queryClient가 로그인 쪽으로 보낸다.
export function AdminShell() {
  const { data: me, isPending, error, refetch, isFetching } = useMe();
  const location = useLocation();
  useTabTitle(location.pathname);
  const qc = useQueryClient();
  const [closed, setClosed] = useState<Record<string, boolean>>({});
  const [menuOpen, setMenuOpen] = useState(false);
  const agents = useAgents(), helpers = hasChat(agents) ? agents.filter((a) => a.agentCd !== AGENT.MEETING) : [];   // 1:1로 물을 도우미가 없으면 단추도 두지 않는다
  const review = useReviewScreens(me);   // 켜지 않은 서버에서는 메뉴가 없다
  const [aiOpen, setAiOpen] = useState(false);
  const aiButton = useRef<HTMLButtonElement>(null);
  const closeAi = useCallback(() => setAiOpen(false), []);

  const [expired, setExpired] = useState(false);
  const resumeFocus = useRef<HTMLElement | null>(null);
  const loginRegion = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    if (expired) {
      if (loginRegion.current && !loginRegion.current.open) loginRegion.current.showModal();
      (loginRegion.current?.querySelector<HTMLElement>("input:not([disabled])") ?? loginRegion.current)?.focus();
    } else if (resumeFocus.current) {
      if (resumeFocus.current.isConnected) resumeFocus.current.focus();
      resumeFocus.current = null;
    }
  }, [expired]);
  useEffect(() => {
    const show = () => {
      if (!resumeFocus.current && document.activeElement instanceof HTMLElement) resumeFocus.current = document.activeElement;
      setExpired(true);
    };
    window.addEventListener("admin-session-expired", show);
    return () => window.removeEventListener("admin-session-expired", show);
  }, []);
  const authenticated = useCallback((next: Me) => {
    if (next.adminUserId !== me?.adminUserId) {
      clearAiStorage();
      qc.clear();
      window.location.reload();
      return;
    }
    qc.setQueryData(ME_KEY, next);
    setExpired(false);
  }, [me?.adminUserId, qc]);

  useEffect(() => {
    if (!me) return;
    let checking = false, pending = false, disposed = false;
    const check = async () => {
      if (document.visibilityState === "hidden" || disposed) return;
      if (checking) { pending = true; return; }
      checking = true;
      try {
        const current = await fetchMe();
        if (!disposed) authenticated(current);
      } catch {
        // 401은 공통 API 처리에서 재로그인을 연다. 통신 실패만으로 기존 글을 버리지 않는다.
      } finally {
        checking = false;
        if (pending && !disposed) { pending = false; void check(); }
      }
    };
    const signal = (event: StorageEvent) => { if (event.key === ADMIN_SESSION_SIGNAL || event.key === null) void check(); };
    const visible = () => { if (document.visibilityState === "visible") void check(); };
    window.addEventListener("storage", signal);
    window.addEventListener("focus", visible);
    document.addEventListener("visibilitychange", visible);
    window.addEventListener("pageshow", visible);
    return () => {
      disposed = true;
      window.removeEventListener("storage", signal);
      window.removeEventListener("focus", visible);
      document.removeEventListener("visibilitychange", visible);
      window.removeEventListener("pageshow", visible);
    };
  }, [authenticated, !!me]);

  if (isPending) return <Loading />;
  // 한 번 읽은 뒤에는 다시 확인하다 실패해도 쓰던 화면을 지우지 않는다. 401은 lib/queryClient가 로그인 쪽으로 보낸다
  if (!me) {
    const down = serverDown(error);
    return (
      <StatePage center title={down ? "서버가 답하지 않습니다" : "로그인 정보를 확인하지 못했습니다"}
        text={down ? "서버가 다시 켜지는 중일 수 있습니다. 5초마다 다시 확인하고, 돌아오면 이 화면이 저절로 이어집니다." : "다시 시도하거나, 계속되면 다시 로그인하세요."}
        actions={
          <>
            <button type="button" className={state.primary} aria-disabled={isFetching} onClick={() => void refetch()}>{isFetching ? "확인하는 중…" : "다시 시도"}</button>
            {!down && <a className={state.secondary} href="/login">로그인 화면으로</a>}
          </>
        } />
    );
  }
  if (!expired && me.stage !== "ACTIVE") return <Navigate to={`/login?next=${encodeURIComponent(location.pathname)}`} replace />;

  async function logout() {
    try {
      await adminCall("/api/admin/auth/logout", { method: "POST" });
    } finally {
      notifyAdminSessionChanged();
      sessionStorage.removeItem(SIGNED_IN);
      clearAiStorage();
      qc.clear();   // 다른 관리자가 같은 창으로 로그인할 때 앞사람 데이터가 남지 않게
      window.location.assign("/login?reason=logout");
    }
  }

  // 반품 (관리자 35 IM-958 A): 주문 목록 바로 아래, 주문 조회가 없는 물류 담당은 그룹 맨 아래
  const shared = SHARED_PAGES.filter((p) => p.anyOf.some((m) => can(me, m)));
  const sharedLink = (p: (typeof SHARED_PAGES)[number]) => {
    const on = location.pathname === p.path || location.pathname.startsWith(`${p.path}/`);
    return (
      <li key={p.path}>
        <Link to={p.path} className={on ? styles.active : undefined} aria-current={on ? "page" : undefined} onClick={() => setMenuOpen(false)}>
          {p.label}
        </Link>
      </li>
    );
  };

  const { centerPages, operationPages: aiPages } = aiNavigation(me, agents, !!review.data?.screens.SUMMARY && review.data.screens.SUMMARY !== "OFF");

  const aiLink = (p: AiPage) => {
    const at = location.pathname, on = at === p.path || (at === "/ai/contests" || at.startsWith("/ai/contests/") ? p.path === "/ai/test-runs" : !!p.also && at.startsWith(p.also) && !(p.label === "관제센터" && (at === "/ops-center/ai" || at.startsWith("/ops-center/ai/"))));
    return <li key={p.path}><Link to={p.path} className={on ? styles.active : undefined} aria-current={on ? "page" : undefined} onClick={() => setMenuOpen(false)}>{p.label}</Link></li>;
  };

  // 그룹 맨 위 대시보드 (관리자 33): 그 대시보드 메뉴 READ 중 하나라도 있으면
  const groups = MENU_GROUPS.map((g) => ({
    ...g,
    dashboards: (DASHBOARDS[g.name] ?? []).filter((d) => d.anyOf.some((m) => can(me, m))),
    items: shownItems(g.items, (c) => can(me, c)),
  })).filter((g) => g.items.length > 0 || g.dashboards.length > 0 || shared.some((p) => p.group === g.name) || (g.name === "운영" && aiPages.length > 0));

  const head = (name: string) => (
    <h2>
      <button type="button" aria-expanded={!closed[name]} onClick={() => setClosed((c) => ({ ...c, [name]: !c[name] }))}>
        {name}
      </button>
    </h2>
  );

  return (
    <>
    {expired && <dialog ref={loginRegion} onCancel={(event) => event.preventDefault()} className={styles.relogin} tabIndex={-1} role="dialog" aria-modal="true" aria-label="다시 로그인" onKeyDown={(event) => {
      if (event.key !== "Tab") return;
      const controls = [...event.currentTarget.querySelectorAll<HTMLElement>("input:not([disabled]), button:not([disabled]), a[href], select:not([disabled]), textarea:not([disabled])")].filter(e => e.getClientRects().length > 0);
      const first = controls[0], last = controls.at(-1);
      if (!first) { event.preventDefault(); return; }
      if (event.shiftKey && (document.activeElement === first || document.activeElement === event.currentTarget)) { event.preventDefault(); last?.focus(); }
      else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
    }}>
      <p>로그인이 만료되었습니다. 같은 계정으로 로그인하면 작성 중인 내용을 이어 쓸 수 있습니다. 다른 계정으로 로그인하면 작성 중인 내용은 버립니다.</p>
      <LoginPage onAuthenticated={authenticated} />
    </dialog>}
    <div inert={expired} className={`${styles.shell} ${aiOpen && helpers.length > 0 ? styles.withAi : ""}`}>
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
        {helpers.length > 0 && (
          <button ref={aiButton} type="button" className={styles.aiButton} aria-label="AI 도우미" aria-expanded={aiOpen} aria-controls="ai-panel" onClick={() => setAiOpen(!aiOpen)}>
            AI<span className={styles.wideOnly}> 도우미</span>
          </button>
        )}
        <button type="button" className={styles.logout} onClick={logout}>
          로그아웃
        </button>
      </header>
      <nav id="admin-nav" className={`${styles.side} ${menuOpen ? styles.sideOpen : ""}`} aria-label="관리자 메뉴">
        {centerPages.length > 0 && (
          <section className={`${styles.group} ${styles.center}`}>
            <h2><button type="button" aria-expanded={!closed.AI} onClick={() => setClosed((c) => ({ ...c, AI: !c.AI }))}>AI Control Center</button></h2>
            {!closed.AI && <ul>{centerPages.map(aiLink)}</ul>}
          </section>
        )}
        {groups.map((g) => {
          const isClosed = !!closed[g.name];
          return (
            <section key={g.name} className={styles.group}>
              {head(g.name)}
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
                  {g.name === "운영" && aiPages.map(aiLink)}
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
                    {shared.filter((p) => p.after === m.code).map(sharedLink)}
                    </Fragment>
                  ))}
                  {shared.filter((p) => p.group === g.name && !g.items.some((m) => m.code === p.after)).map(sharedLink)}
                </ul>
              )}
            </section>
          );
        })}
        {groups.length === 0 && centerPages.length === 0 && <p className={styles.empty}>쓸 수 있는 메뉴가 없습니다. 계정·권한 관리자에게 역할을 요청하세요.</p>}
      </nav>
      <main className={styles.content}>
        <Outlet />
      </main>
      {aiOpen && helpers.length > 0 && <AiPanel agents={helpers} opener={aiButton} onClose={closeAi} />}
    </div>
    </>
  );
}
