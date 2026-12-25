import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";
import { HBarChart } from "../../components/ui/HBarChart";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { LineChart } from "../../components/ui/LineChart";
import { BATCH_RUN_STATUS, label } from "../../config/codes";
import { num, shortDateTime } from "../../lib/format";
import { bytes, clock, COPY_KIND, DISK, DOCKER, fetchOpsStorage, gap, PERIOD_UNIT, STORAGE_DOMAIN, type OpsStorage, type StorageAlarm, type StorageCopy, type StorageDay, type StorageDisk, type StorageSize } from "../../lib/opsCenter";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { every, OpsFrame, RefreshLine, Unread } from "./OpsFrame";
import styles from "./OpsCenter.module.css";

// 관제센터 저장 공간 탭 (용량-1~3 A, 구현 IM-1056~IM-1058). 보기만 하는 화면이다: 지우기, 정리, 로그 비우기 단추를 두지 않는다.
// 재지 못한 것, 멈춘 것, 기준이 없는 것을 정상이나 0으로 보이지 않는다.
const SECONDS = 60, FIRST = 20;
const LEVEL = { DANGER: ["●", "위험"], WARN: ["▲", "주의"], UNKNOWN: ["○", "확인할 수 없음"] } as const;
const RANK = ["DANGER", "WARN", "UNKNOWN"] as const;
const SORTS: [string, string, (s: StorageSize) => number][] = [["", "전체", (s) => s.totalBytes], ["data", "데이터", (s) => s.dataBytes], ["index", "인덱스", (s) => s.indexBytes], ["rows", "예상 행 수", (s) => s.estimatedRows]];
const isDisk = (a: StorageAlarm) => a.kind.startsWith("DISK_");
const worst = (l: StorageAlarm[]) => RANK.find((r) => l.some((a) => a.level === r));
/** 절대 기준은 새 빌드를 멈추던 기준(GiB)과 같은 단위로 적고, 화면의 다른 크기(1,000배)와 헷갈리지 않게 함께 보인다 */
const gib = (n: number) => `${num(Math.round((n / 2 ** 30) * 10) / 10)}GiB(${bytes(n)})`;

function Badge({ level }: { level: StorageAlarm["level"] }) {
  return <span className={level === "DANGER" ? table.badgeStrong : table.badge}><span aria-hidden="true">{LEVEL[level][0]} </span>{LEVEL[level][1]}</span>;
}

/** 어느 기준에 걸렸는지 */
function reason(a: StorageAlarm, d: OpsStorage): string {
  const l = d.limits, bad = a.level === "DANGER";
  switch (a.kind) {
    case "DISK_FREE": return `남은 비율 ${a.value}% (${bad ? `위험 기준 ${l.dangerFreePct}` : `주의 기준 ${l.warnFreePct}`}% 이하)`;
    case "DISK_FREE_BYTES": return `남은 양 ${gib(a.value ?? 0)} (절대 기준 ${gib(l.dangerFreeBytes[a.target ?? ""] ?? 0)} 이하)`;
    case "DISK_DAYS": return `지금처럼 늘면 ${num(a.value)}일 뒤 가득 참 (${bad ? `위험 기준 ${l.dangerDays}` : `주의 기준 ${l.warnDays}`}일 안)`;
    case "DISK_UNREADABLE": return "확인할 수 없습니다. 모자라다는 뜻도 넉넉하다는 뜻도 아닙니다";
    case "COLLECT_STOPPED": return `바깥 수집이 멈춰 디스크와 백업을 알 수 없습니다${d.outside.collectedAt ? `. 마지막 수집 ${shortDateTime(d.outside.collectedAt)}` : ""}`;
    case "BACKUP_NONE": return `${a.target ?? "어느 DB도"} 백업이 하나도 없습니다`;
    case "BACKUP_OLD": return `${a.target}의 마지막 백업이 ${num(a.value)}일 지났습니다 (기준 ${l.backupDays}일)`;
    case "BACKUP_UNFINISHED": return `${a.target} 폴더에 복사하다 멈춘 파일이 ${num(a.value)}개 있습니다`;
    case "BACKUP_PLACE_UNREADABLE": return `${a.target ?? "백업"} 폴더를 확인할 수 없습니다. 백업이 없다는 뜻이 아닙니다`;
    case "RESTORE_FAILED": return `${a.target} 복사본의 복원 시험이 실패했습니다`;
    case "RESTORE_NOT_VERIFIED": return `${a.target} 복사본은 복원해 본 적이 없습니다`;
    default: return a.kind;
  }
}

export function StorageOpsPage() {
  const [paused, setPaused] = useState(false);
  const q = useQuery({ queryKey: ["ops", "storage"], queryFn: fetchOpsStorage, refetchInterval: every(SECONDS, paused) });
  const d = q.data;
  return (
    <OpsFrame q={q}>
      {d && (
        <>
          <RefreshLine seconds={SECONDS} asked={clock(d.respondedAt)} measured={`DB에서 읽은 때 ${shortDateTime(d.database.readAt)} (${num(d.database.everyMinutes)}분마다) · 바깥에서 잰 때 ${shortDateTime(d.outside.collectedAt)}`} stale={d.database.outdated || d.outside.state === "OUTDATED"} error={!!q.error}
            note="크기와 예상 행 수는 MySQL의 어림값입니다. 표가 크게 바뀌기 전에는 며칠 앞의 값일 수 있습니다" paused={paused} onPause={() => setPaused(!paused)} />
          {!d.enabled && <p className={form.notice} role="note">저장 용량 읽기가 꺼져 있습니다. 표 크기와 하루 기록은 보이지 않습니다. 넉넉하다는 뜻이 아닙니다.</p>}
          <Alarms d={d} />
          <Collect d={d} />
          <Disks d={d} />
          <Sizes d={d} />
          <Files d={d} />
          <Trend d={d} />
          <Keep d={d} />
          <Backup d={d} />
        </>
      )}
    </OpsFrame>
  );
}

function Alarms({ d }: { d: OpsStorage }) {
  // 디스크는 하나로 묶어 가장 심한 단계와 걸린 기준을 모두 적는다
  const disks = [...new Set(d.alarms.filter(isDisk).map((a) => a.target))].map((t) => d.alarms.filter((a) => isDisk(a) && a.target === t));
  const rows = [...disks.map((l) => ({ key: `disk-${l[0].target}`, level: worst(l)!, text: `${l[0].target ? label(DISK, l[0].target) : "디스크"}: ${l.map((a) => reason(a, d)).join(", ")}` })),
    ...d.alarms.filter((a) => !isDisk(a)).map((a) => ({ key: a.kind + a.target, level: a.level, text: reason(a, d) }))].sort((a, b) => RANK.indexOf(a.level) - RANK.indexOf(b.level));
  return (
    <section className={page.block} aria-labelledby="st-alarm">
      <h2 id="st-alarm">지금 볼 것</h2>
      {d.outside.state === "OUTDATED" && <p className={form.alert} role="note">바깥 수집이 멈췄습니다. 아래 디스크, 파일, 백업은 {shortDateTime(d.outside.collectedAt)}의 값이고 지금 값이 아닙니다.</p>}
      {rows.length > 0 ? <ul className={styles.alarms} aria-label="알릴 것">{rows.map((r) => <li key={r.key}><Badge level={r.level} /><span>{r.text}</span></li>)}</ul>
        : <p>{d.outside.state === "OFF" ? "바깥 수집을 켜지 않아 디스크와 백업을 판정하지 않았습니다. 정상이라는 뜻이 아닙니다." : "지금 알릴 것이 없습니다."}</p>}
      <p className={form.small}>
        디스크는 남은 비율이 {d.limits.warnFreePct}% 이하면 주의, {d.limits.dangerFreePct}% 이하면 위험입니다. {d.limits.warnDays}일 안에 가득 찰 것 같으면 주의, {d.limits.dangerDays}일 안이면 위험입니다. 남은 양의 절대 기준도 함께 보고, 하나라도 걸리면 더 심한 쪽을 보입니다. 백업은 DB마다 {d.limits.backupDays}일입니다.
        같은 까닭은 최고 관리자에게 하루 한 번 이메일로 알립니다. 이 화면에는 지우거나 정리하는 단추가 없습니다.
      </p>
    </section>
  );
}

const healthName = (kind: string, name: string) => (kind === "DISK" ? label(DISK, name) : kind === "DOCKER" ? "Docker" : kind === "FILES" ? `${name} DB 파일` : `백업 폴더 ${name}`);

/** 수집이 되고 있는지: 마지막으로 성공한 때와, 재지 못하는 것은 무엇이 언제부터인지 */
function Collect({ d }: { d: OpsStorage }) {
  const o = d.outside, h = o.health, bad = (h ?? []).filter((x) => x.failedSince);
  return (
    <section className={page.block} aria-labelledby="st-collect">
      <h2 id="st-collect">수집 상태</h2>
      <div className={table.wrap} role="group" aria-label="수집 상태" tabIndex={0}>
        <table className={table.table}>
          <thead><tr><th scope="col">무엇을</th><th scope="col">상태</th><th scope="col">마지막으로 성공한 때</th><th scope="col">재지 못한 것</th></tr></thead>
          <tbody>
            <tr><th scope="row">DB의 표 크기 (서버가 1시간마다)</th><td className={table.nowrap}>{!d.enabled ? "– 꺼짐" : d.database.outdated ? "✕ 멈춤" : d.database.failedAt ? "✕ 실패" : d.database.readAt ? "✓ 성공" : "○ 아직 읽지 않음"}</td><td className={table.nowrap}>{shortDateTime(d.database.readAt)}</td><td>{d.database.failedAt ? `마지막 실패 ${shortDateTime(d.database.failedAt)}` : "-"}</td></tr>
            <tr><th scope="row">디스크, 파일, 백업 (바깥 수집기가 매시 5분)</th>
              <td className={table.nowrap}>{o.state === "OFF" ? "– 꺼짐" : o.state === "MISSING" ? "✕ 파일이 없음" : o.state === "BROKEN" ? "✕ 읽을 수 없음" : o.state === "OUTDATED" ? "✕ 멈춤" : bad.length > 0 ? "▲ 일부만" : "✓ 성공"}</td>
              <td className={table.nowrap}>{shortDateTime(o.collectedAt)}</td>
              <td>{bad.length > 0 ? <ul className={styles.alarms}>{bad.map((x) => <li key={x.kind + x.name}>{healthName(x.kind, x.name)}: {shortDateTime(x.failedSince)}부터. {x.lastOkAt ? `마지막으로 잰 때 ${shortDateTime(x.lastOkAt)}` : "한 번도 재지 못함"}</li>)}</ul> : o.state === "OFF" || o.state === "MISSING" || o.state === "BROKEN" ? "모두" : h ? "없음" : "옛 수집기라 알 수 없음"}</td></tr>
          </tbody>
        </table>
      </div>
    </section>
  );
}

function DiskCard({ x, d }: { x: StorageDisk; d: OpsStorage }) {
  const mine = d.alarms.filter((a) => isDisk(a) && a.target === x.code), level = worst(mine), f = d.forecasts[x.code], least = d.limits.dangerFreeBytes[x.code], name = label(DISK, x.code);
  if (!x.available || x.totalBytes === null || x.freeBytes === null) return <li><b>{name}</b><p>확인할 수 없음 (빠져 있거나 재지 못함)</p></li>;
  const used = x.totalBytes - x.freeBytes, pct = Math.floor((x.freeBytes / x.totalBytes) * 1000) / 10;
  return (
    <li>
      <b>{name} {level ? <Badge level={level} /> : d.outside.state === "OK" ? <span className={table.badge}><span aria-hidden="true">✓ </span>기준 안</span> : <span className={table.badge}>판정하지 않음</span>}</b>
      <meter aria-label={`${name} 쓴 비율`} min={0} max={x.totalBytes} low={x.totalBytes * (1 - d.limits.warnFreePct / 100)} high={x.totalBytes * (1 - d.limits.dangerFreePct / 100)} optimum={0} value={used}>{num(100 - pct)}%</meter>
      <p>{bytes(used)} 씀 / {bytes(x.totalBytes)} · 남은 것 {bytes(x.freeBytes)} ({pct}%)</p>
      {mine.length > 0 && <p>걸린 기준: {mine.map((a) => reason(a, d)).join(", ")}</p>}
      <p className={page.muted}>절대 기준: {least ? `남은 양 ${gib(least)} 이하면 위험` : "기준 없음 (비율만 봄)"}</p>
      <p className={page.muted}>며칠 뒤 가득 찰까: {!f ? "지금은 계산하지 않음" : f.guess === "DAYS" ? `약 ${num(f.days)}일 (하루 ${bytes(f.bytesPerDay)}씩, 하루 기록 ${f.dayCnt}일치)` : f.guess === "NOT_GROWING" ? "늘지 않음"
        : f.guess === "JUMP" ? "하루에 몰려 늘어 날짜를 말할 수 없음" : f.guess === "GAP" ? "크게 는 때의 기록이 빠져 날짜를 말할 수 없음" : `자료 부족 (하루 기록 ${f.dayCnt}일치. 이레에 걸친 닷새치가 필요합니다)`}</p>
    </li>
  );
}

function Disks({ d }: { d: OpsStorage }) {
  const o = d.outside;
  return (
    <section className={page.block} aria-labelledby="st-disk">
      <h2 id="st-disk">디스크</h2>
      {o.state === "OFF" ? <p className={form.notice} role="note">디스크, Docker, 파일 크기, 백업을 재지 않고 있습니다. 정상이라는 뜻이 아닙니다.</p>
        : o.state === "MISSING" || o.state === "BROKEN" ? <p className={form.alert} role="note">바깥에서 잰 값을 읽을 수 없습니다 ({o.state === "MISSING" ? "파일이 없음" : "파일이 깨졌거나 모르는 모양"}). 정상이라는 뜻이 아닙니다.</p>
        : (
          <>
            {o.disks ? <ul className={styles.disks} aria-label="디스크">{o.disks.map((x) => <DiskCard key={x.code} x={x} d={d} />)}</ul> : <p>디스크를 재지 못했습니다.</p>}
            {o.docker ? (
              <div className={`${table.wrap} ${page.gapTop}`} role="group" aria-label="Docker" tabIndex={0}>
                <table className={table.table}>
                  <thead><tr><th scope="col">Docker</th><th scope="col" className={table.num}>개수</th><th scope="col" className={table.num}>크기</th><th scope="col" className={table.num}>안 쓰는 것</th></tr></thead>
                  <tbody>{o.docker.map((x) => <tr key={x.type}><th scope="row">{label(DOCKER, x.type)}</th><td className={table.num}>{num(x.count)}</td><td className={table.num}>{bytes(x.bytes)}</td><td className={table.num}>{bytes(x.reclaimableBytes)}</td></tr>)}</tbody>
                </table>
              </div>
            ) : <p>Docker의 크기를 재지 못했습니다.</p>}
            <p className={form.small}>안 쓰는 것이 지워도 된다는 뜻은 아닙니다. Docker가 반올림한 값입니다.</p>
          </>
        )}
    </section>
  );
}

function Sizes({ d }: { d: OpsStorage }) {
  const [sp, setSp] = useSearchParams();
  const [all, setAll] = useState(false);
  const { total, domains, tables } = d.database;
  if (!total || !domains || !tables) return <section className={page.block} aria-labelledby="st-domain"><h2 id="st-domain">도메인별 크기</h2>{d.enabled ? <Unread /> : <p>읽기가 꺼져 있어 값이 없습니다.</p>}</section>;
  const domain = domains.find((x) => x.domain === sp.get("domain"))?.domain ?? null, sort = SORTS.find(([k]) => k === (sp.get("sort") ?? "")) ?? SORTS[0];
  const pick = (k: string, v: string | null) => setSp((p) => {
    if (!v || p.get(k) === v) p.delete(k);
    else p.set(k, v);
    return p;
  }, { replace: true });
  const rows = tables.filter((t) => !domain || t.domain === domain).sort((a, b) => sort[2](b) - sort[2](a)), shown = all ? rows : rows.slice(0, FIRST);
  return (
    <>
      <section className={page.block} aria-labelledby="st-domain">
        <h2 id="st-domain">도메인별 크기</h2>
        <KpiGrid label="DB 전체 크기" items={[["total", "전체", total.totalBytes], ["data", "데이터", total.dataBytes], ["index", "인덱스", total.indexBytes], ["free", "파일 안의 빈 곳", total.freeBytes]].map(([key, name, v]) => ({ key: key as string, label: name as string, value: v as number, format: bytes }))
          .concat([{ key: "cnt", label: "표", value: total.tableCnt ?? 0, format: (n) => `${num(n)}개` }])} />
        <HBarChart title="도메인마다 전체 크기" bars={domains.map((x) => ({ label: label(STORAGE_DOMAIN, x.domain), value: x.totalBytes }))} format={bytes} />
        <div className={table.wrap} role="group" aria-label="도메인별 크기" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">도메인 (누르면 아래 표를 거름)</th><th scope="col" className={table.num}>표</th><th scope="col" className={table.num}>데이터</th><th scope="col" className={table.num}>인덱스</th><th scope="col" className={table.num}>전체</th><th scope="col" className={table.num}>예상 행 수</th></tr></thead>
            <tbody>{domains.map((x) => <tr key={x.domain}><th scope="row"><button type="button" className={page.toolSmall} aria-pressed={domain === x.domain} onClick={() => pick("domain", x.domain)}>{label(STORAGE_DOMAIN, x.domain)}</button></th><td className={table.num}>{num(x.tableCnt)}</td><td className={table.num}>{bytes(x.dataBytes)}</td><td className={table.num}>{bytes(x.indexBytes)}</td><td className={table.num}>{bytes(x.totalBytes)}</td><td className={table.num}>약 {num(x.estimatedRows)}</td></tr>)}</tbody>
          </table>
        </div>
      </section>
      <section className={page.block} aria-labelledby="st-table">
        <h2 id="st-table">표별 크기 · {domain ? label(STORAGE_DOMAIN, domain) : "전체"}</h2>
        <p className={page.muted}>예상 행 수는 MySQL의 어림값입니다. 센 값이 아니고 크게 다를 수 있습니다.</p>
        <div className={styles.filter} role="group" aria-label="정렬">{SORTS.map(([k, n]) => <button key={k} type="button" className={page.toolSmall} aria-pressed={sort[0] === k} onClick={() => pick("sort", k)}>{n}</button>)}</div>
        <div className={table.wrap} role="group" aria-label="표별 크기" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">표</th><th scope="col">도메인</th><th scope="col" className={table.num}>데이터</th><th scope="col" className={table.num}>인덱스</th><th scope="col" className={table.num}>전체</th><th scope="col" className={table.num}>파일 안의 빈 곳</th><th scope="col" className={table.num}>예상 행 수</th></tr></thead>
            <tbody>{shown.map((t) => <tr key={t.name}><th scope="row"><code>{t.name}</code></th><td className={table.nowrap}>{label(STORAGE_DOMAIN, t.domain)}</td><td className={table.num}>{bytes(t.dataBytes)}</td><td className={table.num}>{bytes(t.indexBytes)}</td><td className={table.num}>{bytes(t.totalBytes)}</td><td className={table.num}>{bytes(t.freeBytes)}</td><td className={table.num}>약 {num(t.estimatedRows)}</td></tr>)}</tbody>
          </table>
        </div>
        {rows.length > FIRST && <p><button type="button" className={page.toolSmall} aria-expanded={all} onClick={() => setAll(!all)}>{all ? "접기" : `나머지 ${num(rows.length - FIRST)}개 펼치기`}</button></p>}
      </section>
    </>
  );
}

function Files({ d }: { d: OpsStorage }) {
  const f = d.outside.files;
  return (
    <section className={page.block} aria-labelledby="st-file">
      <h2 id="st-file">실제 파일 크기와 로그</h2>
      {!f ? <p className={form.notice} role="note">DB 폴더의 파일 크기를 재지 못했습니다. 위의 크기는 MySQL이 계산한 논리 크기이고, 디스크의 파일은 이보다 큽니다.</p> : (
        <div className={table.wrap} role="group" aria-label="파일 크기" tabIndex={0}>
          <table className={table.table}>
            <thead><tr><th scope="col">DB</th>{["표 파일", "변경 기록 (binlog)", "redo", "undo", "임시 파일", "시스템 파일", "합"].map((n) => <th key={n} scope="col" className={table.num}>{n}</th>)}</tr></thead>
            <tbody>{f.map((x) => {
              const v = [x.tables, x.binlog, x.redo, x.undo, x.temp, x.system];
              return <tr key={x.db}><th scope="row">{x.db}</th>{x.available ? [...v, v.reduce<number>((a, n) => a + (n ?? 0), 0)].map((n, i) => <td key={i} className={table.num}>{bytes(n)}</td>) : <td colSpan={7}>확인할 수 없음 (꺼져 있거나 읽지 못함)</td>}</tr>;
            })}</tbody>
          </table>
        </div>
      )}
      <p className={form.small}>바깥에서 잰 때 {shortDateTime(d.outside.collectedAt)}. 파일은 위의 논리 크기보다 큽니다. 표 파일은 미리 넉넉히 잡아 두고, redo와 undo는 정해진 크기만큼 늘 자리를 차지합니다. binlog는 30일 지난 것을 MySQL이 지웁니다.</p>
    </section>
  );
}

const plus = (n: number) => `${n > 0 ? "+" : n < 0 ? "−" : ""}${bytes(Math.abs(n))}`;
const dayBefore = (s: string) => new Date(Date.parse(`${s}T00:00:00Z`) - 86_400_000).toISOString().slice(0, 10);

function Trend({ d }: { d: OpsStorage }) {
  const h = (d.history ?? []).filter((x): x is StorageDay & { totalBytes: number; domains: Record<string, number> } => x.totalBytes !== null && x.domains !== null);
  const daily = h.filter((x) => x.daily), last = h.at(-1);
  // 빠진 날은 줄을 만들고 값을 비운다: 선이 끊기고 0으로 보이지 않게
  const days: string[] = [];
  if (daily.length > 0) for (let s = daily.at(-1)!.date; s >= daily[0].date && days.length < 31; s = dayBefore(s)) days.unshift(s);
  const at = (s: string) => h.find((x) => x.date === s);
  const big = last ? Object.entries(last.domains).sort((a, b) => b[1] - a[1]).slice(0, 3).map(([k]) => k) : [];
  const months = [...new Map(h.map((x) => [x.date.slice(0, 7), x])).values()].reverse();
  return (
    <section className={page.block} aria-labelledby="st-trend">
      <h2 id="st-trend">늘어난 양</h2>
      {d.history === null ? <p>{d.enabled ? "하루 기록을 아직 읽지 못했습니다." : "읽기가 꺼져 있어 값이 없습니다."}</p> : h.length === 0 ? <p>하루 기록이 아직 없습니다. 매일 06:40에 하나씩 쌓입니다.</p> : (
        <>
          {days.length > 1 && <LineChart title="하루마다 DB 크기 (논리 크기)" labels={days.map((s) => s.slice(5))} format={bytes} empty="기록 없음"
            series={[{ name: "전체", values: days.map((s) => at(s)?.totalBytes ?? null) }, ...big.map((k) => ({ name: label(STORAGE_DOMAIN, k), values: days.map((s) => at(s)?.domains[k] ?? null) }))]} />}
          <div className={table.wrap} role="group" aria-label="하루마다 크기" tabIndex={0}>
            <table className={table.table}>
              <thead><tr><th scope="col">날짜</th><th scope="col" className={table.num}>전체</th><th scope="col" className={table.num}>전날보다</th><th scope="col">가장 많이 는 도메인</th></tr></thead>
              <tbody>{[...days].reverse().map((s) => {
                const x = at(s), y = at(dayBefore(s));
                const top = x && y ? Object.keys(x.domains).map((k) => [k, x.domains[k] - (y.domains[k] ?? 0)] as const).sort((a, b) => b[1] - a[1])[0] : undefined;
                return <tr key={s}><th scope="row" className={table.nowrap}>{s}</th>{x ? <><td className={table.num}>{bytes(x.totalBytes)}</td><td className={table.num}>{y ? plus(x.totalBytes - y.totalBytes) : "전날 기록 없음"}</td><td>{top && top[1] > 0 ? `${label(STORAGE_DOMAIN, top[0])} ${plus(top[1])}` : "-"}</td></> : <td colSpan={3}>기록 없음</td>}</tr>;
              })}</tbody>
            </table>
          </div>
          {months.length > 1 && (
            <div className={`${table.wrap} ${page.gapTop}`} role="group" aria-label="달마다 크기" tabIndex={0}>
              <table className={table.table}>
                <thead><tr><th scope="col">달의 마지막 기록</th><th scope="col" className={table.num}>전체</th><th scope="col" className={table.num}>앞 달 기록보다</th></tr></thead>
                <tbody>{months.map((x, i) => <tr key={x.date}><th scope="row" className={table.nowrap}>{x.date}</th><td className={table.num}>{bytes(x.totalBytes)}</td><td className={table.num}>{months[i + 1] ? plus(x.totalBytes - months[i + 1].totalBytes) : "-"}</td></tr>)}</tbody>
              </table>
            </div>
          )}
          <p className={form.small}>표 크기는 MySQL의 통계라 날마다 고르게 늘지 않고 계단처럼 뜁니다. 하루치보다 몇 주의 흐름을 보세요. 디스크가 며칠 뒤 찰지는 이 값이 아니라 디스크의 하루 기록으로 계산합니다.</p>
        </>
      )}
    </section>
  );
}

function Keep({ d }: { d: OpsStorage }) {
  return (
    <section className={page.block} aria-labelledby="st-keep">
      <h2 id="st-keep">보관 기간과 파기</h2>
      <div className={table.wrap} role="group" aria-label="보관 기간과 파기" tabIndex={0}>
        <table className={table.table}>
          <thead><tr><th scope="col">표와 대상</th><th scope="col">보관 기간</th><th scope="col">지우는 작업</th><th scope="col">마지막 실행</th><th scope="col">근거</th></tr></thead>
          <tbody>{d.retention.map((r) => (
            <tr key={r.table + r.what}>
              <td><code>{r.table}</code><div className={page.muted}>{r.what}</div></td>
              <td>{r.periodText}{r.periodValue && ` ${r.periodValue}${label(PERIOD_UNIT, r.periodUnit)}`}</td>
              <td>{!r.jobCd ? "지우는 작업 없음" : <>{r.job?.jobNm ?? r.jobCd}{r.job && <div className={page.muted}>{r.job.schedule}</div>}{!!r.job?.stopped && <span className={table.badgeStrong}>사용 중지</span>}</>}</td>
              <td>{!r.jobCd ? "-" : !r.job ? "읽지 못함" : r.job.lastRunId === null || r.job.lastRunId === undefined ? "한 번도 돌지 않음" : <>{label(BATCH_RUN_STATUS, r.job.lastStatus)} · {shortDateTime(r.job.lastEndedAt)}<div className={page.muted}>처리 {num(r.job.successCnt)}건{!!r.job.failureCnt && ` · 실패 ${num(r.job.failureCnt)}건`} (그 작업 전체) · <Link to={`/batches/runs/${r.job.lastRunId}`}>실행 기록 ›</Link></div></>}</td>
              <td>{r.basis}</td>
            </tr>
          ))}</tbody>
        </table>
      </div>
      <p className={form.small}>기간이 지난 행이 몇 개 남았는지는 아직 세지 않습니다. 처리 건수는 작업 하나가 여러 표를 함께 다룬 합입니다.</p>
    </section>
  );
}

const RESTORE: Record<string, string> = { PASSED: "✓ 통과", FAILED: "● 실패", UNREADABLE: "✕ 기록을 읽지 못함", NOT_VERIFIED: "○ 해 보지 않음" };

function Backup({ d }: { d: OpsStorage }) {
  const { places, copies } = d.outside;
  const old = (c: StorageCopy) => Math.max(0, Math.floor(gap(c.copiedAt, d.respondedAt) / 86_400_000));
  return (
    <section className={page.block} aria-labelledby="st-backup">
      <h2 id="st-backup">백업과 복원 시험</h2>
      {d.expectedBackupDbs.length === 0 && <p className={form.notice} role="note">있어야 할 DB의 목록을 정하지 않았습니다. 백업이 하나도 없는 DB가 있어도 알 수 없습니다.</p>}
      {!places || !copies ? <p>백업 상태를 읽지 못했습니다. 백업이 없다는 뜻이 아닙니다.</p> : (
        <>
          <p>{places.map((p) => `${p.name} ${p.available ? `확인함${p.unfinishedCnt > 0 ? `, 복사하다 멈춘 파일 ${p.unfinishedCnt}개` : ""}` : "확인할 수 없음"}`).join(" · ")}</p>
          <div className={table.wrap} role="group" aria-label="백업" tabIndex={0}>
            <table className={table.table}>
              <thead><tr><th scope="col">복사본</th><th scope="col">방법</th><th scope="col">복사한 때</th><th scope="col" className={table.num}>크기</th><th scope="col">검사값</th><th scope="col">복원 시험</th><th scope="col" className={table.num}>재고와 원장이 다른 행</th></tr></thead>
              <tbody>
                {copies.length === 0 && <tr><td colSpan={7} className={table.empty}>{places.every((p) => p.available) ? "복사본이 없습니다." : "볼 수 있는 폴더에는 복사본이 없습니다."}</td></tr>}
                {[...copies].sort((a, b) => b.copiedAt.localeCompare(a.copiedAt)).map((c) => (
                  <tr key={c.place + c.name}>
                    <td>{c.name}<div className={page.muted}>{c.db} · {c.place}</div></td><td className={table.nowrap}>{label(COPY_KIND, c.kind)}</td><td className={table.nowrap}>{shortDateTime(c.copiedAt)}<div className={page.muted}>{num(old(c))}일 지남</div></td><td className={table.num}>{bytes(c.bytes)}</td>
                    <td className={table.nowrap}>{c.checksumSaved ? "있음" : "없음"}</td><td className={table.nowrap}>{RESTORE[c.restoreResult] ?? c.restoreResult}{c.restoreTestedAt && <div className={page.muted}>{shortDateTime(c.restoreTestedAt)}</div>}</td><td className={table.num}>{c.ledgerMismatchRows === null ? "재지 않음" : num(c.ledgerMismatchRows)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
      <p className={form.small}>통과는 켜지고, 모든 표가 읽히고, 외래 키가 맞았다는 뜻입니다. 업무가 도는지는 보지 않았습니다. 방법이 다르면 크기를 서로 견주지 않습니다.</p>
    </section>
  );
}
