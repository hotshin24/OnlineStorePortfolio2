import styles from "./OpsCenter.module.css";
import { RatioGauge } from "../../components/ui/RatioGauge";
import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { LineChart } from "../../components/ui/LineChart";
import { label } from "../../config/codes";
import { num, shortDateTime } from "../../lib/format";
import { AREA, clock, fetchOpsSystem, ms, type Area, type SysPoint } from "../../lib/opsCenter";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { every, OpsFrame, RefreshLine } from "./OpsFrame";

// 관제센터 시스템 탭. 지금 값은 5초마다 한 칸만, 흐름(180칸)은 30초마다 받는다.
const SECONDS = 5, HISTORY_SECONDS = 30, GROUP = 6;
const AREAS: Area[] = ["CUSTOMER", "ADMIN", "WEBHOOK", "AI"];
const CANT = "잴 수 없음";
const HINT = "마우스나 ←/→로 때마다의 값을 봅니다";
const one = (n: number) => n.toLocaleString("ko-KR", { maximumFractionDigits: 1 });

/** 5초 칸 여섯을 30초로. 모두 null이면 null */
function group(points: SysPoint[]): SysPoint[][] {
  const out: SysPoint[][] = [];
  for (let end = points.length; end > 0; end -= GROUP) out.unshift(points.slice(Math.max(0, end - GROUP), end));
  return out;
}
const biggest = (g: SysPoint[], f: (p: SysPoint) => number | null) => g.map(f).reduce<number | null>((a, v) => (v === null ? a : a === null ? v : Math.max(a, v)), null);
const rate = (g: SysPoint[], a: Area) => g.reduce((s, p) => s + p.api[a].requests, 0) / (g.reduce((s, p) => s + p.seconds, 0) || 1);

export function SystemOpsPage() {
  const [paused, setPaused] = useState(false);
  const q = useQuery({ queryKey: ["ops", "system"], queryFn: () => fetchOpsSystem(0), refetchInterval: every(SECONDS, paused) });
  const h = useQuery({ queryKey: ["ops", "history"], queryFn: () => fetchOpsSystem(180), refetchInterval: every(HISTORY_SECONDS, paused) });
  const d = q.data, n = d?.now, old = !!d && !d.collecting;
  const g = group(h.data?.points ?? []), at = g.map((x) => clock(x[x.length - 1].at));
  const three = (f: (x: SysPoint[], a: Area) => number | null) => (["CUSTOMER", "ADMIN", "AI"] as Area[]).map((a) => ({ name: label(AREA, a), values: g.map((x) => f(x, a)) }));
  return (
    <OpsFrame q={q}>
      {d && (
        <>
          <RefreshLine seconds={SECONDS} asked={clock(d.respondedAt)} measured={n ? `서버가 값을 잰 때 ${clock(n.at)} (서버는 ${d.everySeconds}초마다 잼)` : "아직 잰 값이 없음"} stale={false} error={!!q.error}
            note={`이 서버의 값, 켠 때 ${shortDateTime(d.startedAt)}. 다시 켜면 사라집니다`} paused={paused} onPause={() => setPaused(!paused)} />
          {old && <p className={form.alert} role="alert">{n ? `서버가 값을 재지 못하고 있습니다. 아래는 ${clock(n.at)}에 잰 옛 값입니다.` : "서버가 아직 값을 재지 않았습니다. 켠 직후라면 5초 뒤에 나옵니다."}</p>}
          {n && (
            <>
              <section className={page.block} aria-labelledby="sys-now">
                <h2 id="sys-now">지금</h2>

                <div className={styles.systemKpis}><KpiGrid colored label="서버 상태" items={[
                  { key: "sys", label: "서버 CPU", value: n.processCpuPct, unit: "%", format: one, empty: CANT },
                  { key: "heap", label: "힙 메모리(Heap)", value: n.heapUsedMb, unit: "MB", empty: CANT, sub: d.heapMaxMb === null ? "상한은 잴 수 없음" : `상한 ${num(d.heapMaxMb)}MB` },
                  { key: "gc", label: `메모리 정리(GC, 최근 ${Math.round(n.seconds)}초)`, value: n.gcCount, unit: "번", empty: CANT, sub: n.gcMs === null ? undefined : `멈춘 시간 ${one(n.gcMs)}ms` },
                  { key: "th", label: "스레드", value: n.threads, unit: "개", empty: CANT },
                  { key: "db", label: "쓰는 DB 연결", value: n.dbActive, unit: "개", empty: CANT, sub: d.db.max === null ? undefined : `최대 ${num(d.db.max)}개${n.ai ? `, AI가 ${num(n.ai.dbAccesses)}개` : ""}` },
                  { key: "wait", label: "연결을 기다리는 요청", value: n.dbWaiting, unit: "개", empty: CANT }, { key: "to", label: "연결을 못 얻은 횟수", value: d.db.timeouts, unit: "번", empty: CANT, sub: "서버를 켠 뒤" },
                ].filter((item) => ["sys", "heap", "db", "wait"].includes(item.key))} /></div>
              </section>
              <section className={`${page.block} ${styles.primary}`} aria-labelledby="sys-resources">
                <h2 id="sys-resources">최근 15분 자원 사용률</h2>
                {!!h.error && <p role="alert">자원 이력 갱신 실패 · 마지막 수신 자료입니다.</p>}
                <LineChart height={300} title="서버 CPU · Heap · DB 연결 사용률" labels={(h.data?.points ?? []).map((p) => clock(p.at))} format={(v) => `${one(v)}%`} series={[
                  { name: '서버 CPU', values: (h.data?.points ?? []).map((p) => p.processCpuPct) },
                  { name: 'Heap', values: (h.data?.points ?? []).map((p) => p.heapUsedMb !== null && d.heapMaxMb !== null && d.heapMaxMb > 0 ? p.heapUsedMb / d.heapMaxMb * 100 : null) },
                  { name: 'DB 연결', values: (h.data?.points ?? []).map((p) => p.dbActive !== null && d.db.max !== null && d.db.max > 0 ? p.dbActive / d.db.max * 100 : null) },
                ]} />
                <p className={form.small}>서버가 수집한 이력 · Heap과 DB는 현재 상한 기준 · 재시작하면 이력이 초기화됩니다.</p>
              </section>
              <section className={page.block} aria-labelledby="sys-area">
                <h2 id="sys-area">업무와 AI 나눠 보기</h2>
                <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="업무와 AI" tabIndex={0}>
                  <table className={table.table}>
                    <thead><tr><th scope="col">구역</th><th scope="col" className={table.num}>초당 요청</th><th scope="col" className={table.num}>오류 (5xx)</th><th scope="col" className={table.num}>거절 (4xx)</th><th scope="col" className={table.num}>p50</th><th scope="col" className={table.num}>p95</th><th scope="col" className={table.num}>p99</th></tr></thead>
                    <tbody>{AREAS.map((a) => {
                      const v = n.api[a];
                      return <tr key={a}><th scope="row">{label(AREA, a)}</th><td className={table.num}>{one(v.requests / n.seconds)}</td><td className={table.num}>{num(v.serverErrors)}</td><td className={table.num}>{num(v.clientErrors)}</td>{[v.p50, v.p95, v.p99].map((p, i) => <td key={i} className={table.num}>{p === null ? "요청 없음" : ms(p)}</td>)}</tr>;
                    })}</tbody>
                  </table>
                </div></details>
                <p className={form.small}>요청과 오류는 최근 {Math.round(n.seconds)}초, 응답 시간은 최근 {d.windowSeconds}초의 값입니다. CPU와 메모리는 업무와 AI로 나눠 잴 수 없습니다.</p>
              </section>
            </>
          )}
                {n && <details><summary>현재 자원 사용률 게이지 보기</summary><div className={`${page.grid2} ${styles.gauges}`}>
                  {n.processCpuPct !== null && <RatioGauge used={n.processCpuPct} limit={100} label="서버 CPU 사용률" description={`${one(n.processCpuPct)}%`} />}
                  {n.heapUsedMb !== null && d.heapMaxMb !== null && <RatioGauge used={n.heapUsedMb} limit={d.heapMaxMb} label="힙 메모리(Heap) 사용률" description={`${num(n.heapUsedMb)} / ${num(d.heapMaxMb)} MB`} />}
                  {n.dbActive !== null && d.db.max !== null && <RatioGauge used={n.dbActive} limit={d.db.max} label="DB 연결 사용률" description={`${num(n.dbActive)} / ${num(d.db.max)}개`} />}
                </div></details>}
          {n && <KpiGrid colored label="시스템 보조 지표" items={[
            { key: 'systemCpu', label: `컴퓨터 전체 CPU (${d.cpuCount}개)`, value: n.systemCpuPct, unit: '%', format: one, empty: CANT },
            { key: 'gc', label: '메모리 정리(GC)', value: n.gcCount, unit: '번', sub: n.gcMs === null ? undefined : `멈춘 시간 ${one(n.gcMs)}ms` },
            { key: 'threads', label: '스레드', value: n.threads, unit: '개' },
            { key: 'timeouts', label: '연결을 못 얻은 횟수', value: d.db.timeouts, unit: '번', sub: '서버를 켠 뒤' },
          ]} />}
          <section className={page.block} aria-labelledby="sys-flow">
            <h2 id="sys-flow">최근 15분</h2>
            {h.error ? <p className={form.alert} role="alert">흐름을 읽지 못했습니다.</p> : (
              <div className={page.grid2}>
                <LineChart hint={HINT} title="응답 시간 p95 (ms)" labels={at} series={three((x, a) => biggest(x, (p) => p.api[a].p95))} format={one} empty="요청 없음" />
                <LineChart hint={HINT} title="초당 요청" labels={at} series={three(rate)} format={one} empty={CANT} />
                <LineChart hint={HINT} title="DB 연결 (개)" labels={at} series={[{ name: "쓰는 연결", values: g.map((x) => biggest(x, (p) => p.dbActive)) }, { name: "기다리는 요청", values: g.map((x) => biggest(x, (p) => p.dbWaiting)) }]} format={one} empty={CANT} />
                <LineChart hint={HINT} title="힙 메모리(Heap, MB)" labels={at} series={[{ name: "쓰는 양", values: g.map((x) => biggest(x, (p) => p.heapUsedMb)) }]} format={(v) => num(Math.round(v))} empty={CANT} />
              </div>
            )}
            {g.length < 2 && <p className={form.small}>서버를 켠 뒤 기록이 아직 두 구간 미만이라 추세를 판단할 수 없습니다. 수집이 쌓이면 선으로 이어집니다.</p>}
            <p className={form.small}>점 하나가 약 30초입니다. 요청 수는 평균, 나머지는 그 30초의 가장 큰 값입니다. 잰 값이 없는 때는 선이 끊깁니다.</p>
          </section>
          <section className={page.block} aria-labelledby="sys-slow">
            <h2 id="sys-slow">평균이 긴 주소 10개 (서버를 켠 뒤)</h2>
            <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="평균이 긴 주소" tabIndex={0}>
              <table className={table.table}>
                <thead><tr><th scope="col">구역</th><th scope="col">주소 틀</th><th scope="col" className={table.num}>요청</th><th scope="col" className={table.num}>평균</th><th scope="col" className={table.num}>최근 가장 긴 것</th><th scope="col" className={table.num}>오류 (5xx)</th></tr></thead>
                <tbody>
                  {d.slowest.length === 0 && <tr><td colSpan={6} className={table.empty}>아직 요청이 없습니다.</td></tr>}
                  {d.slowest.map((s) => <tr key={s.method + s.uri}><td>{label(AREA, s.area)}</td><td>{s.method} {s.uri}</td><td className={table.num}>{num(s.requests)}</td><td className={table.num}>{ms(s.avgMs)}</td><td className={table.num}>{s.recentMaxMs === null ? "최근 요청 없음" : ms(s.recentMaxMs)}</td><td className={table.num}>{num(s.serverErrors)}</td></tr>)}
                </tbody>
              </table>
            </div></details>
          </section>
          <section className={page.block} aria-labelledby="sys-total">
            <h2 id="sys-total">켠 뒤 합계</h2>
            <details><summary>표로 보기</summary><div className={table.wrap} role="group" aria-label="켠 뒤 합계" tabIndex={0}>
              <table className={table.table}>
                <thead><tr><th scope="col">구역</th><th scope="col" className={table.num}>요청</th><th scope="col" className={table.num}>거절 (4xx)</th><th scope="col" className={table.num}>오류 (5xx)</th></tr></thead>
                <tbody>{[...AREAS, "OPS" as Area].map((a) => <tr key={a}><th scope="row">{label(AREA, a)}</th><td className={table.num}>{num(d.sinceStart[a].requests)}</td><td className={table.num}>{num(d.sinceStart[a].clientErrors)}</td><td className={table.num}>{num(d.sinceStart[a].serverErrors)}</td></tr>)}</tbody>
              </table>
            </div></details>
          </section>
        </>
      )}
    </OpsFrame>
  );
}
