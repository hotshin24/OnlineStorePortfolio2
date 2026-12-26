import { useQuery } from "@tanstack/react-query";
import { fetchAccessLogs } from "../../lib/audit";
import { num } from "../../lib/format";
import { Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";
import table from "../../components/ui/Table.module.css";

/** 기존 목록에서 받은 실제 발생 시각만 센다. 전체 집계로 표시하지 않는다. */
export function SecurityHours({ today, baseAt }: { today: string; baseAt: string }) {
  const q = useQuery({ queryKey:["securityRecentHours",today,baseAt],
    queryFn:() => fetchAccessLogs(new URLSearchParams({from:today,to:today,page:"1",size:"100"})),
    staleTime:60_000, refetchOnWindowFocus:false });
  const list = q.data?.page.items ?? [];
  const hours = Array.from({length:24},(_,hour)=>({ hour, count:list.filter(r=>String(r.accessedAt).slice(0,10)===today && Number(String(r.accessedAt).slice(11,13))===hour).length }));
  const max = Math.max(1,...hours.map(h=>h.count));
  const invalid = list.some(r=>!/^\d{4}-\d\d-\d\d[T ]\d\d:/.test(String(r.accessedAt)) || String(r.accessedAt).slice(0,10)!==today || !Number.isInteger(Number(String(r.accessedAt).slice(11,13))) || Number(String(r.accessedAt).slice(11,13))>23);
  return <Section id="sec-hourly" title="최근 접속 기록의 발생 시간대" note="오늘 (진행 중) · 최근 100건 한정 열지도">
    {q.isPending ? <p>접속 기록의 발생 시각을 읽는 중입니다.</p> : q.isError ? <p role="alert">발생 시각을 읽지 못했습니다. <button type="button" onClick={()=>q.refetch()}>다시 시도</button></p> : invalid ? <p>발생 시각이 누락된 기록이 있어 시간대로 나누지 않습니다.</p> : <>
      <p className={d.cellSub}>오늘 전체 {num(q.data!.page.totalCnt)}건 중 최근 {num(list.length)}건만 표시합니다. 전체 시간대 분포가 아닙니다. 0은 읽어 온 기록에 없다는 뜻입니다. 이 조회도 접속 기록에 남습니다.</p>
      <div className={d.hourMap} role="group" aria-label="오늘 최근 접속 기록 최대 100건의 시간대별 건수">
        {hours.map(h=><div key={h.hour} tabIndex={0} title={`${h.hour}시: 최근 기록 중 ${h.count}건`} style={{background:`color-mix(in srgb, var(--c-series-1) ${10+55*h.count/max}%, var(--c-surface))`}}><span>{h.hour}시</span><b>{h.count}</b></div>)}
      </div>
      <p className={d.cellSub}>색이 진할수록 최근 기록이 많습니다. 전체 보안 건수는 위 카드와 아래 일별 추이를 확인하세요.</p>
      <details><summary>표로 보기</summary><div className={table.wrap}><table className={table.table}><thead><tr><th>시간</th><th>최근 조회 기록 중 건수</th></tr></thead><tbody>{hours.map(h=><tr key={h.hour}><td>{h.hour}시</td><td>{h.count}</td></tr>)}</tbody></table></div></details>
    </>}
  </Section>;
}
