import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { fetchRecentMembers, n, rows, sec, type Row } from "../../lib/dashboards";
import { useAccessReason, reasonReady } from "../../lib/accessReason";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { DonutChart } from "../../components/ui/DonutChart";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { LineChart } from "../../components/ui/LineChart";
import { Loading } from "../../components/ui/Loading";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { label, SALES_CHANNEL } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

// 3. 회원 대시보드 (관리자 33, 참고 이미지 "고객 대시보드", 이름은 사용자 지시로 회원): 회원 현황 · 가입·탈퇴 추이 · 등급 분포 · 최근 가입 회원 10명(열람 사유)
export function MembersDashboard() {
  return (
    <DashboardFrame name="members" title="회원 대시보드">
      {(data) => {
        const today = data.baseAt.slice(0, 10);
        const st = sec<Row>(data, "status")!;
        const trend = rows(data.sections.trend);
        const grades = rows(data.sections.grades);
        const monthFrom = `${today.slice(0, 8)}01`;
        return (
          <>
            <Section id="mbr-status" title="회원 현황" note="테스트 계정 제외 · 오늘은 현재 조회, 과거는 일별 집계 · 탈퇴 확정 원장과 집계의 대조가 진행 중입니다" link={<Link to="/members">회원 목록 ›</Link>}>
              <div className={d.memberStatus}>{Object.values(st).every(v => typeof v !== "number" || v === 0) ? <p>회원 현황 집계가 모두 0명입니다. 가입·탈퇴 추이와 조회 기준을 함께 확인하세요.</p> : <KpiGrid colored label="회원 현황" items={[
                { key: "join", label: "오늘 가입", value: n(st.joinToday), unit: "명", delta: n(st.joinDelta), deltaLabel: "어제 대비", to: `/members?from=${today}&to=${today}` },
                { key: "month", label: "이번 달 가입", value: n(st.joinMonth), unit: "명", to: `/members?from=${monthFrom}&to=${today}` },
                { key: "login", label: "오늘 로그인", value: n(st.loginToday), unit: "명", help: "오늘 마지막으로 로그인한 회원 수" },
                { key: "wd", label: "이번 달 탈퇴 확정", value: n(st.withdrawnMonth), unit: "명" },
                { key: "wdp", label: "탈퇴 유예 중", value: n(st.withdrawalPending), unit: "명", to: "/members?status=WITHDRAWAL_PENDING" },
                { key: "dor", label: "휴면", value: n(st.dormant), unit: "명", to: "/members?status=DORMANT" },
                { key: "all", label: "전체 회원", value: n(st.total), unit: "명", sub: "정상·휴면·탈퇴 유예·정지" },
              ]} />}</div>
            </Section>
            <div className={d.insights}>
              <Section id="mbr-trend" title="최근 14일 가입·탈퇴" note="일 회원 통계 (오늘은 바로 센 값)">
                <div className={d.stack}>
                  {trend.every((r) => n(r.joinCnt) === 0 && n(r.withdrawalConfirmedCnt) === 0 && n(r.dormantConvertedCnt) === 0) ? <p className={form.small}>이 기간에는 가입·탈퇴 확정·휴면 전환 기록이 없습니다.</p> : <LineChart height={300} title="최근 14일 가입·탈퇴·휴면 전환" labels={trend.map((r) => String(r.dt).slice(5))} format={(v) => `${num(v)}명`}
                    series={[
                      { name: "가입", values: trend.map((r) => n(r.joinCnt)) },
                      { name: "탈퇴 확정", values: trend.map((r) => n(r.withdrawalConfirmedCnt)) },
                      { name: "휴면 전환", values: trend.map((r) => n(r.dormantConvertedCnt)) },
                    ]} />}
                  <details><summary>표로 보기</summary><div className={table.wrap}>
                    <table className={table.table}>
                      <thead><tr><th>날짜</th><th className={table.num}>가입</th><th className={table.num}>탈퇴 확정</th><th className={table.num}>휴면 전환</th></tr></thead>
                      <tbody>
                        {[...trend].reverse().slice(0, 7).map((r) => (
                          <tr key={String(r.dt)}>
                            <td className={table.nowrap}>{String(r.dt)}</td>
                            <td className={table.num}>{num(n(r.joinCnt))}</td><td className={table.num}>{num(n(r.withdrawalConfirmedCnt))}</td>
                            <td className={table.num}>{num(n(r.dormantConvertedCnt))}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div></details>
                </div>
              </Section>
              <Section id="mbr-grade" title="등급 분포" note="최근 일 회원 통계 기준">
                {grades.length === 0 ? <p className={form.small}>등급 분포 자료가 없습니다.</p> : (
                  <DonutChart title="회원 등급 구성비" totalLabel="회원" format={(v) => `${num(v)}명`} parts={grades.map((g) => ({ label: String(g.gradeNm), value: n(g.cnt) }))} />
                )}
              </Section>
            </div>
            <RecentMembers />
          </>
        );
      }}
    </DashboardFrame>
  );
}

/** 최근 가입 회원 10명: 이름은 가린 값, 열람 사유를 고르면 불러오고 접속 기록이 남는다 (회원 목록과 같은 규칙) */
function RecentMembers() {
  const reason = useAccessReason();
  const ready = reasonReady(reason);
  const q = useQuery({
    queryKey: ["dashboard", "members-recent", ready ? reason.code : null],
    queryFn: () => fetchRecentMembers(reason!),
    enabled: ready,
    staleTime: 60_000,
    refetchOnWindowFocus: false,
  });
  return (
    <Section id="mbr-recent" title="최근 가입 회원 10명" note="이름은 가린 값 · 조회하면 개인정보 접속 기록이 남습니다">
      <AccessReasonBar />
      {!ready && <p className={form.small}>열람 사유를 고르면 최근 가입 회원이 보입니다.</p>}
      {q.isLoading && ready && <Loading />}
      {q.error && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {q.data && (
        <details><summary>표로 보기</summary><div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>가입 일시</th><th>회원번호</th><th>이름</th><th>등급</th><th>가입 채널</th><th>가입 유입 출처</th></tr></thead>
            <tbody>
              {q.data.length === 0 && <tr><td colSpan={6} className={table.empty}>가입한 회원이 없습니다.</td></tr>}
              {q.data.map((r) => (
                <tr key={String(r.memberNo)}>
                  <td className={table.nowrap}>{shortDateTime(r.joinedAt)}</td>
                  <td className={table.nowrap}><Link to={`/members/${r.memberNo}`}>{String(r.memberNo)}</Link></td>
                  <td className={table.nowrap}>{String(r.memberNm ?? "-")}</td>
                  <td className={table.nowrap}>{String(r.gradeNm ?? "-")}</td>
                  <td className={table.nowrap}>{label(SALES_CHANNEL, r.joinChannelCd)}</td>
                  <td>{String(r.sourceVal ?? "(direct)")}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div></details>
      )}
    </Section>
  );
}
