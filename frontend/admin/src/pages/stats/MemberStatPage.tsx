import { chartValues } from "../../lib/statReadability";
import { StatCoverage } from "./StatCoverage";
import { Fragment, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { BarChart } from "../../components/ui/BarChart";
import { LineChart } from "../../components/ui/LineChart";
import { DonutChart } from "../../components/ui/DonutChart";
import { ExcelExportButton } from "../../components/ui/ExcelExport";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { MEMBER_SUM_KEYS, byDate, fetchMembersResult, n0, sum, thisMonth, type Row, useStatQuery } from "../../lib/stats";
import { SALES_CHANNEL, label } from "../../config/codes";
import { StatAiCard } from "./StatAiCard";
import { StatForm } from "./StatForm";
import { MemberStatTabs } from "./MemberStatTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { SortHead, type SortDir } from "../../components/ui/SortHead";

// 관리자 17 회원 통계 (설계 통계 ② 9~11, ST-16 B·ST-17 A·ST-18 A, 구현 IM-221 A, 화면 IM-739~IM-743).
// 가입·탈퇴·휴면 건수는 날짜마다 합계(채널은 펼침), 상태별 회원 수·등급 분포는 기간 마지막 날 값 (회원 ID·개인정보 없음)
const KEYS = ["from", "to", "channel"];
const STATE_KEYS = [["activeMemberCnt", "정상"], ["dormantMemberCnt", "휴면"], ["withdrawalPendingMemberCnt", "탈퇴 유예"], ["suspendedMemberCnt", "정지"]] as const;
const GRADES = ["WELCOME", "SILVER", "GOLD", "PLATINUM", "BLACK"];

function Cells({ r }: { r: Row }) {
  return <>{MEMBER_SUM_KEYS.map((k) => <td key={k} className={table.num}>{num(n0(r[k]))}</td>)}</>;
}

export function MemberStatPage() {
  const defaults = thisMonth();
  const query = useStatQuery(KEYS, defaults);
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["statMembers", query.toString()], queryFn: () => fetchMembersResult(query) });
  const [open, setOpen] = useState<Set<string>>(new Set());
  const [dir, setDir] = useState<SortDir>("desc");   // 날짜 표는 최신이 위 (IM-935 B), 막대그래프는 시간 순 그대로
  const rows = q.data?.rows ?? [];
  const days = byDate(rows, "statDt", MEMBER_SUM_KEYS);
  const total = sum(rows, MEMBER_SUM_KEYS);
  const last = days.at(-1);
  const lastRows = last?.channels ?? [];
  const late = q.data?.lateDates?.find((d) => d.statDt === last?.date);
  const isLive = !!last && (last.live || last.date === q.data?.coverage?.liveDate);
  const snapshot = isLive ? "집계 전" : late ? `나중에 채운 값(${late.createdDt} 집계)` : "";
  const state = sum(lastRows, STATE_KEYS.map(([k]) => k));
  const grade: Record<string, number> = {};
  for (const r of lastRows) for (const [k, v] of Object.entries((r.gradeMemberCount as Record<string, number>) ?? {})) grade[k] = (grade[k] ?? 0) + n0(v);
  const oneChannel = !!query.get("channel");
  const toggle = (d: string) => setOpen((p) => { const n = new Set(p); if (n.has(d)) n.delete(d); else n.add(d); return n; });

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>회원 통계</h1></div>
      <MemberStatTabs />
      <p className={form.small}>가입 채널 기준, 테스트 계정은 뺌. 상태별 회원 수·등급 분포는 처음 집계한 때의 값이며, 나중에 채운 날은 집계 날짜를 따로 표시합니다. 다시 집계해도 이 값은 고치지 않습니다. 회원 목록·상세로는 이어지지 않습니다.</p>
      <StatForm keys={KEYS} defaults={defaults} hint="최대 366일" busy={q.isFetching}
        extra={(v, set) => <SelectField label="가입 채널" value={v.channel ?? ""} onChange={(x) => set("channel", x)} list={SALES_CHANNEL} empty="전체" />}
        tools={can(me, "SYS_STAT_MEMBER", "EXPORT") ? <ExcelExportButton path="/api/admin/stats/members/export" query={query} /> : null} />
      {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
      {q.data && (
        <>
          <StatCoverage coverage={q.data.coverage} />
          {/* 그래프 (관리자 30 IM-946): 일별은 꺾은선, 상태는 원, 등급은 막대(등급 순서) */}
          <LineChart empty="집계 전·자료 없음" title="일별 가입·탈퇴·휴면 (명)" format={(n) => `${num(n)}명`} tick={num} labels={days.map((d) => `${d.date.slice(5)}${d.live || d.date === q.data?.coverage?.liveDate ? " 집계 전" : ""}`)}
            series={[["joinCnt", "가입"], ["withdrawalConfirmedCnt", "탈퇴 확정"], ["dormantConvertedCnt", "휴면 전환"]].map(([k, n]) => ({ name: n, values: chartValues(days, k, q.data?.coverage?.liveDate) }))} />
          {last && <>
            <p className={form.small}>상태·등급 기준일: {last.date} · {isLive ? "집계 전 원천 조회 값" : "처음 집계한 때의 값"}</p>
            <div className={styles.grid2}>
              <div>{snapshot && <p className={form.small}>{snapshot}</p>}
              <DonutChart title={`회원 상태 (${last.date})`} format={(n) => `${num(n)}명`} totalLabel="회원"
                parts={STATE_KEYS.map(([k, l]) => ({ label: l, value: n0(state[k]) }))} /></div>
              <div>{snapshot && <p className={form.small}>{snapshot}</p>}
              <BarChart showValues wrapLabels title={`등급 분포 (${last.date}, 정상 회원)`} format={(n) => `${num(n)}명`}
                bars={[...GRADES, ...Object.keys(grade).filter((k) => !GRADES.includes(k))].filter((k) => k in grade).map((k) => ({ label: k, value: grade[k] }))} /></div>
            </div>
          </>}
          <StatAiCard title="AI 회원 통계 분석" screenCd="MEMBER_STAT" from={query.get("from")!} to={query.get("to")!} option={query.get("channel")} optionLabel={oneChannel ? label(SALES_CHANNEL, query.get("channel")) : "가입 채널 전체"} examples={["가장 많이 가입한 날을 알려 주세요."]} />
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><SortHead label="일자" dir={dir} onToggle={() => setDir(dir === "asc" ? "desc" : "asc")} /><th>가입 채널</th><th>가입</th><th>탈퇴 확정</th><th>휴면 전환</th><th>휴면 해제</th></tr></thead>
              <tbody>
                <tr><th>기간 합계</th><td /><Cells r={total} /></tr>
                {days.length === 0 && <tr><td colSpan={6} className={table.empty}>기간 안에 행이 없습니다.</td></tr>}
                {(dir === "desc" ? [...days].reverse() : days).map((d) => (
                  <Fragment key={d.date}>
                    <tr className={oneChannel ? undefined : table.clickable} onClick={oneChannel ? undefined : () => toggle(d.date)} aria-expanded={oneChannel ? undefined : open.has(d.date)}>
                      <td className={table.nowrap}>{d.date}{d.live && <span className={table.badge}> 집계 전</span>}</td>
                      <td>{oneChannel ? label(SALES_CHANNEL, query.get("channel")) : `전체 ${open.has(d.date) ? "▴" : "▾"}`}</td>
                      <Cells r={d.total} />
                    </tr>
                    {!oneChannel && open.has(d.date) && d.channels.map((c) => (
                      <tr key={String(c.joinChannelCd)}><td /><td className={styles.muted}>{label(SALES_CHANNEL, c.joinChannelCd) || String(c.joinChannelCd)}</td><Cells r={c} /></tr>
                    ))}
                  </Fragment>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </>
  );
}
