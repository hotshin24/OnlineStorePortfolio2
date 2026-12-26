import { HBarChart } from "../../components/ui/HBarChart";
import { Link } from "react-router";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num, shortDateTime } from "../../lib/format";
import { KpiGrid, type Kpi } from "../../components/ui/KpiGrid";
import { TodoGrid, type TodoCell } from "../../components/ui/TodoGrid";
import { LineChart } from "../../components/ui/LineChart";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

// 8. 관리자·보안 대시보드 (관리자 33 IM-952 B): 관리자 계정 · 오늘 개인정보 처리 · 정기 점검 기한 · 최근 14일
export function SecurityDashboard() {
  return (
    <DashboardFrame name="security" title="관리자·보안 대시보드">
      {(data) => {
        const today = data.baseAt.slice(0, 10);
        const acc = sec<Row>(data, "accounts");
        const t = sec<Row>(data, "today");
        const due = sec<Row>(data, "due") ?? {};
        const trend = data.sections.trend === undefined ? undefined : rows(data.sections.trend);
        const log = (q: string) => `/pii-access-logs?from=${today}&to=${today}&${q}`;
        const dayMs = 86_400_000;
        const dueCell = (key: string, name: string, to: string): TodoCell | null => {
          const r = due[key] as Row | undefined;
          if (!r) return null;
          const dueDt = String(r.dueDt ?? "");
          const has = dueDt !== "" && dueDt !== "null";
          const left = has ? Math.round((new Date(`${dueDt}T00:00:00`).getTime() - new Date(`${today}T00:00:00`).getTime()) / dayMs) : 0;
          const last = r.lastAt && r.lastAt !== "null" && r.lastAt !== "" ? `마지막 ${shortDateTime(r.lastAt)}` : "완료 기록 없음";
          return { key, label: name, count: 0, to, late: has && left < 0,
            text: has ? `${dueDt.slice(5)} ${left < 0 ? `(기한 지남 ${-left}일)` : left === 0 ? "(오늘)" : `(${left}일 남음)`}` : "-",
            note: `다음 기한 · ${last}` };
        };
        const dueCells = [dueCell("PII_REVIEW", "접속 기록 점검", "/pii-access-logs/review"),
          dueCell("PERMISSION_REVIEW", "권한 정기 점검", "/admin-roles/review"),
          dueCell("PURGE_REVIEW", "파기 결과 확인", "/pii-access-logs/purge-review"),
          ...("OPEN_BREACHES" in due ? [{ key: "BREACH", label: "진행 중 유출 사고", count: n(due.OPEN_BREACHES), to: "/pii-breaches" }] : [])]
          .filter((x): x is TodoCell => x !== null);
        const accounts: Kpi[] = acc ? [
          { key: "a", label: "사용 중", value: n(acc.activeCnt), unit: "명", to: "/admin-users?status=ACTIVE" },
          { key: "p", label: "대기 (첫 로그인 전)", value: n(acc.pendingCnt), unit: "명", to: "/admin-users?status=PENDING" },
          { key: "l", label: "잠김", value: n(acc.lockedCnt), unit: "명", to: "/admin-users?status=LOCKED" },
          { key: "s", label: "장기 미사용 잠금 임박", value: n(acc.inactiveSoonCnt), unit: "명",
            sub: `${n(acc.inactiveLockDays)}일 미사용이면 잠금 · ${n(acc.inactiveWarnDays)}일 전부터` },
          { key: "r", label: "퇴사 (이번 달)", value: n(acc.retiredMonthCnt), unit: "명", sub: `전체 퇴사 ${num(n(acc.retiredCnt))}명`, to: "/admin-users?status=RETIRED" },
        ] : [];
        return (
          <>
            {acc && (
              <Section id="sec-acc" title="계정 현황" link={<Link to="/admin-users">관리자 계정 ›</Link>}>
                <KpiGrid colored label="관리자 계정" items={accounts} />
              </Section>
            )}
            {t && (
              <Section id="sec-today" title="오늘 보안" note="오늘 0시~지금 · 개인정보 접속 기록" link={<Link to="/pii-access-logs">접속 기록 ›</Link>}>
                <HBarChart title="오늘 보안 유형별 건수 (중복 가능)" format={(v) => `${num(v)}건`} bars={[["loginFailure", "로그인 실패"], ["offHours", "업무 시간 밖 조회"], ["download", "다운로드"], ["unmask", "가림 해제"]].filter(([k]) => typeof t[k] === "number").map(([k, label]) => ({ label, value: n(t[k]) }))} />
                <KpiGrid colored label="오늘 개인정보 처리" items={[
                  { key: "f", label: "로그인 실패", value: n(t.loginFailure), unit: "건", to: log("resultCd=FAILED"), help: "로그인·2차 인증 실패" },
                  { key: "o", label: "업무 시간 밖 조회", value: n(t.offHours), unit: "건", help: "법정 영업일이 아니거나 08:00~20:00 밖의 개인정보 처리" },
                  { key: "d", label: "개인정보 다운로드", value: n(t.download), unit: "건", to: log("accessTypeCd=DOWNLOAD") },
                  { key: "u", label: "가림 해제", value: n(t.unmask), unit: "건", to: log("accessTypeCd=UNMASK") },
                ]} />
              </Section>
            )}
            <div className={d.two}>
              <Section id="sec-due" title="점검 기한" note="권한 있는 점검만">
                <TodoGrid label="점검 기한" cells={dueCells} />
              </Section>
              {trend && (
                <Section id="sec-trend" title="최근 14일 로그인 실패·개인정보 조회">
                  <LineChart title="최근 14일 로그인 실패·대량 조회·다운로드와 가림 해제" labels={trend.map((r) => String(r.dt).slice(5))} format={(v) => `${num(v)}건`}
                    series={[{ name: "로그인 실패", values: trend.map((r) => n(r.loginFailureCnt)) },
                      { name: "대량 조회", values: trend.map((r) => n(r.bulkViewCnt)) },
                      { name: "다운로드·가림 해제", values: trend.map((r) => n(r.downloadUnmaskCnt)) }]} />
                  <div className={`${table.wrap} ${d.gapTop}`}>
                    <table className={table.table}>
                      <thead><tr><th>날짜</th><th className={table.num}>로그인 실패</th><th className={table.num}>대량 조회</th><th className={table.num}>다운로드·가림 해제</th></tr></thead>
                      <tbody>{[...trend].reverse().slice(0, 7).map((r) => (
                        <tr key={String(r.dt)}><td className={table.nowrap}>{String(r.dt)}</td><td className={table.num}>{num(n(r.loginFailureCnt))}</td>
                          <td className={table.num}>{num(n(r.bulkViewCnt))}</td><td className={table.num}>{num(n(r.downloadUnmaskCnt))}</td></tr>
                      ))}</tbody>
                    </table>
                  </div>
                </Section>
              )}
            </div>
          </>
        );
      }}
    </DashboardFrame>
  );
}
